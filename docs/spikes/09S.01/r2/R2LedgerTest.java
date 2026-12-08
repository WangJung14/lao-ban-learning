package com.laoban;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.security.MessageDigest;
import static com.laoban.CF06PostgresResearchTest.*;
import static org.junit.jupiter.api.Assertions.*;

// Research schema: full synthetic HSK1 review ledger, not actual catalog membership.
// All real baseline migrations are applied; no production schema changes.
class R2LedgerTest {
 static final String S="r2_research.";
 static final ObjectMapper M=new ObjectMapper();
 static JsonNode fixture, binding, publication;
 static UUID draft,editor,reviewer,rightsActor,publisher,editorSession,reviewerSession,rightsSession,publisherSession;
 static UUID release;
 static String content,reportPin,approvalPin,rightsPin,reviewPin;
 static String hash(Object x)throws Exception{
  return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Parity.parse(M.writeValueAsBytes(x))));
 }
 static UUID uuid(JsonNode x,String key){return UUID.fromString(x.path(key).asText());}
 static String json(Object x)throws Exception{return new String(Parity.parse(M.writeValueAsBytes(x)),java.nio.charset.StandardCharsets.UTF_8);}
 static UUID actor(UUID id){
  j.update("INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at) VALUES (?,?,'fixture','ADMIN','ACTIVE',now())",id,id+"@example.test");
  UUID session=u();j.update("INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at) VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')",session,id,u());return session;
 }
 @BeforeAll static void start()throws Exception{
  CF06PostgresResearchTest.setup();
  fixture=M.readTree(Files.readString(Path.of(System.getProperty("r2.ledger"))));binding=fixture.path("binding");publication=fixture.path("publication");
  draft=uuid(binding,"draftId");editor=uuid(fixture,"editorId");reviewer=uuid(fixture,"reviewerId");rightsActor=u();publisher=u();
  release=uuid(fixture.path("rights"),"learningReleaseId");content=publication.path("contentDigest").asText();
  reportPin=publication.path("validationReportDigest").asText();approvalPin=publication.path("validationDigest").asText();rightsPin=publication.path("rightsDigest").asText();reviewPin=publication.path("reviewSetDigest").asText();
  editorSession=actor(editor);reviewerSession=actor(reviewer);rightsSession=actor(rightsActor);publisherSession=actor(publisher);
  j.execute("CREATE SCHEMA r2_research");
  j.execute("CREATE TABLE "+S+"draft(id uuid PRIMARY KEY,version bigint NOT NULL, binding jsonb NOT NULL,closed boolean NOT NULL DEFAULT false)");
  j.execute("CREATE TABLE "+S+"duty(draft_id uuid REFERENCES "+S+"draft(id),actor uuid REFERENCES identity_users(id),duty text CHECK(duty IN ('EDITOR','REVIEWER','RIGHTS','PUBLISHER')),PRIMARY KEY(draft_id,duty),UNIQUE(draft_id,actor))");
  j.execute("CREATE TABLE "+S+"item(draft_id uuid REFERENCES "+S+"draft(id),subject text,body jsonb NOT NULL,PRIMARY KEY(draft_id,subject))");
  j.execute("CREATE TABLE "+S+"review(seq bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,id uuid UNIQUE NOT NULL,draft_id uuid,subject text,reviewer uuid NOT NULL REFERENCES identity_users(id),record jsonb NOT NULL,FOREIGN KEY(draft_id,subject) REFERENCES "+S+"item(draft_id,subject))");
  j.execute("CREATE INDEX r2_latest_review ON "+S+"review(draft_id,subject,seq DESC)");
  j.execute("CREATE TABLE "+S+"rights(seq bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,id uuid UNIQUE NOT NULL,draft_id uuid REFERENCES "+S+"draft(id),actor uuid REFERENCES identity_users(id),content_digest text NOT NULL,status text NOT NULL CHECK(status IN ('CLEARED','RESTRICTED','PENDING')),allowed boolean NOT NULL,CHECK(NOT allowed OR status='CLEARED'))");
  j.execute("CREATE TABLE "+S+"approval(seq bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,id uuid UNIQUE NOT NULL,draft_id uuid REFERENCES "+S+"draft(id),actor uuid REFERENCES identity_users(id),report_digest text NOT NULL,result text NOT NULL CHECK(result IN ('APPROVED','REJECTED')))");
  j.execute("CREATE TABLE "+S+"publication(draft_id uuid PRIMARY KEY REFERENCES "+S+"draft(id),actor uuid REFERENCES identity_users(id),request_id uuid NOT NULL,report_digest text NOT NULL,approval_digest text NOT NULL,rights_digest text NOT NULL,review_digest text NOT NULL)");
  j.execute("CREATE TABLE "+S+"audit(draft_id uuid PRIMARY KEY REFERENCES "+S+"publication(draft_id))");
  j.execute("CREATE TABLE "+S+"outbox(draft_id uuid PRIMARY KEY REFERENCES "+S+"publication(draft_id))");
  j.execute("CREATE TABLE "+S+"device(install_id uuid PRIMARY KEY,owner_id uuid NOT NULL REFERENCES identity_users(id),thumbprint text UNIQUE NOT NULL,epoch bigint NOT NULL CHECK(epoch>0),revoked boolean NOT NULL DEFAULT false)");
  j.execute("CREATE TABLE "+S+"nonce(id uuid PRIMARY KEY,owner_id uuid NOT NULL REFERENCES identity_users(id),session_id uuid NOT NULL REFERENCES identity_sessions(id),install_id uuid NOT NULL REFERENCES "+S+"device(install_id),epoch bigint NOT NULL,purpose text NOT NULL CHECK(purpose IN ('ENTITLEMENT','TIME_ANCHOR')),digest text NOT NULL,expires_at timestamptz NOT NULL,consumed boolean NOT NULL DEFAULT false)");
  j.execute("CREATE TABLE "+S+"issued(nonce_id uuid PRIMARY KEY REFERENCES "+S+"nonce(id),digest text NOT NULL)");

  j.execute("""
    CREATE FUNCTION r2_research.immutable() RETURNS trigger LANGUAGE plpgsql AS $$
    BEGIN RAISE EXCEPTION 'append-only ledger'; END $$;
    """);
  for(String table:List.of("review","rights","approval","publication"))j.execute("CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON "+S+table+" FOR EACH ROW EXECUTE FUNCTION "+S+"immutable()");
  try(Connection c=connection()){
   update(c,"INSERT INTO "+S+"draft VALUES (?,7,?::jsonb,false)",draft,json(binding));
   for(var e:Map.of("EDITOR",editor,"REVIEWER",reviewer,"RIGHTS",rightsActor,"PUBLISHER",publisher).entrySet())update(c,"INSERT INTO "+S+"duty VALUES (?,?,?)",draft,e.getValue(),e.getKey());
   try(var items=c.prepareStatement("INSERT INTO "+S+"item VALUES (?,?,?::jsonb)");var reviews=c.prepareStatement("INSERT INTO "+S+"review(id,draft_id,subject,reviewer,record) VALUES (?,?,?,?,?::jsonb)")){
    for(JsonNode row:fixture.path("rows")){
     JsonNode rec=row.path("record"),payload=rec.path("payload");String key=subject(payload);
     items.setObject(1,draft);items.setString(2,key);items.setString(3,json(row.path("body")));items.addBatch();
     reviews.setObject(1,uuid(rec,"reviewId"));reviews.setObject(2,draft);reviews.setString(3,key);reviews.setObject(4,reviewer);reviews.setString(5,json(rec));reviews.addBatch();
    }
    items.executeBatch();reviews.executeBatch();
   }
   UUID rd=uuid(fixture.path("rights").path("learningRights"),"decisionId"),ad=uuid(fixture.path("approval"),"decisionId");
   update(c,"INSERT INTO "+S+"rights(id,draft_id,actor,content_digest,status,allowed) VALUES (?,?,?,?,'CLEARED',true)",rd,draft,rightsActor,content);
   update(c,"INSERT INTO "+S+"approval(id,draft_id,actor,report_digest,result) VALUES (?,?,?,?,'APPROVED')",ad,draft,reviewer,reportPin);
   c.commit();
  }
 }
 @AfterAll static void stop(){CF06PostgresResearchTest.end();}
 static String subject(JsonNode p)throws Exception{return json(Map.of("kind",p.path("kind"),"subject",p.path("subject")));}
 static String fence(Connection c,UUID actor,UUID session,String duty)throws SQLException{
  // Stable order across all assigned duty principals. Scope changes must take same prefix.
  try(var p=prepared(c,"SELECT id FROM identity_users WHERE id IN (SELECT actor FROM "+S+"duty WHERE draft_id=?) ORDER BY id FOR SHARE",draft);var rs=p.executeQuery()){int n=0;while(rs.next())n++;if(n!=4)return "SCOPE";}
  if(one(c,"SELECT id FROM identity_sessions WHERE id=? FOR SHARE",session)==null)return "SESSION";
  lock(c,"SELECT id FROM "+S+"draft WHERE id=? FOR UPDATE",draft);
  if(!yes(one(c,"SELECT EXISTS(SELECT 1 FROM "+S+"duty d JOIN identity_users u ON u.id=d.actor WHERE d.draft_id=? AND d.actor=? AND d.duty=? AND u.status='ACTIVE' AND u.role='ADMIN')",draft,actor,duty)))return "DUTY";
  if(!yes(one(c,"SELECT user_id=? AND revoked_at IS NULL AND access_expires_at>clock_timestamp() FROM identity_sessions WHERE id=?",actor,session)))return "SESSION";
  return "OK";
 }
 static String reviewSet(Connection c)throws Exception{
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",reviewer))||!yes(one(c,"SELECT EXISTS(SELECT 1 FROM "+S+"duty WHERE draft_id=? AND actor=? AND duty='REVIEWER')",draft,reviewer)))return null;
  long version=((Number)one(c,"SELECT version FROM "+S+"draft WHERE id=?",draft)).longValue();
  if(version!=binding.path("draftVersion").asLong())return null;
  var receipts=new ArrayList<Map<String,String>>();
  try(var p=prepared(c,"""
   SELECT i.subject,i.body,r.id,r.reviewer,r.record FROM r2_research.item i
   LEFT JOIN LATERAL (SELECT * FROM r2_research.review r WHERE r.draft_id=i.draft_id AND r.subject=i.subject ORDER BY seq DESC LIMIT 1) r ON true
   WHERE i.draft_id=? ORDER BY i.subject
   """,draft);var rs=p.executeQuery()){
   while(rs.next()){
    if(rs.getString("record")==null||!reviewer.equals(rs.getObject("reviewer")) )return null;
    JsonNode record=M.readTree(rs.getString("record")),p0=record.path("payload");
    if(!"APPROVED".equals(record.path("decision").asText())||!record.path("active").asBoolean()||!reviewer.equals(uuid(record,"reviewerId"))||!rs.getObject("id").equals(uuid(record,"reviewId"))||!subject(p0).equals(rs.getString("subject"))||!hash(M.readTree(rs.getString("body"))).equals(p0.path("bodyDigest").asText()))return null;
    for(String key:List.of("draftId","draftVersion","dependency","contextDigest"))if(!binding.path(key).equals(p0.path(key)))return null;
    receipts.add(Map.of("reviewId",record.path("reviewId").asText(),"reviewDigest",hash(record)));
   }
  }
  if(receipts.size()!=fixture.path("rows").size())return null;
  receipts.sort(Comparator.comparing(m->m.get("reviewId")));
  // Full review-set > 256 KiB; canonical hash of ordered, individually bounded records
  // in exact existing CF03 format, no single oversized raw JSON parser invocation.
  var md=MessageDigest.getInstance("SHA-256");
  md.update("{\"purpose\":\"LEARNING_REVIEW_SET_V2_CANDIDATE\",\"receipts\":[".getBytes(java.nio.charset.StandardCharsets.UTF_8));
  boolean first=true;for(var receipt:receipts){if(!first)md.update((byte)',');first=false;md.update(json(receipt).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
  md.update("]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));return HexFormat.of().formatHex(md.digest());
 }
 static String publish(Connection c,UUID actor,UUID session,UUID request)throws Exception{
  String auth=fence(c,actor,session,"PUBLISHER");if(!auth.equals("OK"))return auth;
  if(yes(one(c,"SELECT closed FROM "+S+"draft WHERE id=?",draft)))return "CLOSED";
  String rs=reviewSet(c);if(!reviewPin.equals(rs))return "REVIEW_STALE";
  if(!yes(one(c,"SELECT EXISTS(SELECT 1 FROM "+S+"duty d JOIN identity_users u ON u.id=d.actor WHERE d.draft_id=? AND d.actor=? AND d.duty='RIGHTS' AND u.status='ACTIVE' AND u.role='ADMIN')",draft,rightsActor)))return "RIGHTS_STALE";
  String learning;
  try(var p=prepared(c,"SELECT * FROM "+S+"rights WHERE draft_id=? ORDER BY seq DESC LIMIT 1",draft);var row=p.executeQuery()){
   if(!row.next()||!row.getBoolean("allowed")||!"CLEARED".equals(row.getString("status"))||!content.equals(row.getString("content_digest"))||!rightsActor.equals(row.getObject("actor")))return "RIGHTS_STALE";
   learning=hash(Map.of("purpose","LEARNING_RIGHTS_V2_R1","learningReleaseId",release.toString(),"contentDigest",content,"decisionId",row.getObject("id").toString(),"status","CLEARED","offlineAllowed",true));
  }
  var report=(com.fasterxml.jackson.databind.node.ObjectNode)fixture.path("report").deepCopy();
  String combined=hash(Map.of("catalog",report.path("catalogRightsDigest").asText(),"companion",learning));
  report.put("learningRightsDigest",learning);report.put("rightsDigest",combined);report.put("reviewSetDigest",rs);
  String rd=hash(report);
  if(!rightsPin.equals(combined)||!reportPin.equals(rd))return "RIGHTS_STALE";
  try(var p=prepared(c,"SELECT * FROM "+S+"approval WHERE draft_id=? ORDER BY seq DESC LIMIT 1",draft);var row=p.executeQuery()){
   if(!row.next()||!reviewer.equals(row.getObject("actor"))||!"APPROVED".equals(row.getString("result"))||!rd.equals(row.getString("report_digest")))return "APPROVAL_STALE";
   String ad=hash(Map.of("purpose","LEARNING_VALIDATION_APPROVAL_V2_R1","decisionId",row.getObject("id").toString(),"reviewerId",reviewer.toString(),"result","APPROVED","active",true,"validationReportDigest",rd));
   if(!approvalPin.equals(ad))return "APPROVAL_STALE";
   update(c,"INSERT INTO "+S+"publication VALUES (?,?,?,?,?,?,?)",draft,actor,request,rd,ad,combined,rs);
  }
  update(c,"UPDATE "+S+"draft SET closed=true WHERE id=?",draft);
  update(c,"INSERT INTO "+S+"audit VALUES (?)",draft);update(c,"INSERT INTO "+S+"outbox VALUES (?)",draft);return "OK";
 }
 // Every test rolls back; committed full fixture is shared read-only.
 @Test void fullPersistedReviewSetMatchesManifest()throws Exception{
  assertEquals(7561,count("SELECT count(*) FROM "+S+"review"));
  try(Connection c=connection()){assertEquals("OK",fence(c,publisher,publisherSession,"PUBLISHER"));assertEquals(reviewPin,reviewSet(c));c.rollback();}
 }
 @Test void publisherDistinctFromEditorReviewerRights()throws Exception{
  try(Connection c=connection()){for(UUID[] x:new UUID[][]{{editor,editorSession},{reviewer,reviewerSession},{rightsActor,rightsSession}})assertEquals("DUTY",publish(c,x[0],x[1],u()));assertEquals("SESSION",publish(c,publisher,editorSession,u()));c.rollback();}
 }
 @Test void publicationAndRollbackAtomic()throws Exception{
  try(Connection c=connection()){assertEquals("OK",publish(c,publisher,publisherSession,u()));assertEquals("CLOSED",publish(c,publisher,publisherSession,u()));c.rollback();}
  for(String t:List.of("publication","audit","outbox"))assertEquals(0,count("SELECT count(*) FROM "+S+t));
 }
 @Test void editInvalidatesAllReviews()throws Exception{
  try(Connection c=connection()){assertEquals("OK",fence(c,editor,editorSession,"EDITOR"));update(c,"UPDATE "+S+"draft SET version=8 WHERE id=?",draft);assertEquals("REVIEW_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void changedBodyWithoutVersionStillRejected()throws Exception{
  try(Connection c=connection()){assertEquals("OK",fence(c,editor,editorSession,"EDITOR"));update(c,"UPDATE "+S+"item SET body=body||'{\"unexpected\":true}'::jsonb WHERE subject=(SELECT min(subject) FROM "+S+"item)");assertEquals("REVIEW_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void newRejectionOverridesOldApproval()throws Exception{
  try(Connection c=connection()){assertEquals("OK",fence(c,reviewer,reviewerSession,"REVIEWER"));
   JsonNode old=fixture.path("rows").get(0).path("record");var rec=(com.fasterxml.jackson.databind.node.ObjectNode)old.deepCopy();UUID id=u();rec.put("reviewId",id.toString());rec.put("decision","REJECTED");
   update(c,"INSERT INTO "+S+"review(id,draft_id,subject,reviewer,record) VALUES (?,?,?,?,?::jsonb)",id,draft,subject(rec.path("payload")),reviewer,json(rec));assertEquals("REVIEW_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void renewalInvalidatesReport()throws Exception{
  try(Connection c=connection()){assertEquals("OK",fence(c,rightsActor,rightsSession,"RIGHTS"));update(c,"INSERT INTO "+S+"rights(id,draft_id,actor,content_digest,status,allowed) VALUES (?,?,?,?,'CLEARED',true)",u(),draft,rightsActor,content);assertEquals("RIGHTS_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void latestApprovalRejects()throws Exception{
  try(Connection c=connection()){assertEquals("OK",fence(c,reviewer,reviewerSession,"REVIEWER"));update(c,"INSERT INTO "+S+"approval(id,draft_id,actor,report_digest,result) VALUES (?,?,?,?,'REJECTED')",u(),draft,reviewer,reportPin);assertEquals("APPROVAL_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void ledgerRowsAreAppendOnly()throws Exception{
  try(Connection c=connection()){assertThrows(SQLException.class,()->update(c,"UPDATE "+S+"review SET record=record WHERE seq=1"));c.rollback();}
  try(Connection c=connection()){assertThrows(SQLException.class,()->update(c,"DELETE FROM "+S+"rights WHERE draft_id=?",draft));c.rollback();}
  try(Connection c=connection()){assertThrows(SQLException.class,()->update(c,"DELETE FROM "+S+"approval WHERE draft_id=?",draft));c.rollback();}
 }
 @Test void revokedSessionAndReviewerDemotion()throws Exception{
  try(Connection c=connection()){update(c,"UPDATE identity_sessions SET revoked_at=now() WHERE id=?",publisherSession);assertEquals("SESSION",publish(c,publisher,publisherSession,u()));c.rollback();}
  try(Connection c=connection()){update(c,"UPDATE identity_users SET role='USER' WHERE id=?",reviewer);assertEquals("REVIEW_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 // Persistence-only fence for already verified proof, not native attestation.
 // Actual identity session is the stable refresh-family ID on V4/V5.
 record Device(UUID install,UUID nonce,String digest){}
 static Device newDevice(String purpose)throws Exception{
  UUID install=u(),nonce=u();String thumb=hash(Map.of("syntheticKey",install.toString())),digest=hash(Map.of("syntheticRequest",nonce.toString()));
  j.update("INSERT INTO "+S+"device VALUES (?,?,?,1,false)",install,publisher,thumb);
  j.update("INSERT INTO "+S+"nonce VALUES (?,?,?,?,1,?,?,now()+interval '5 minutes',false)",nonce,publisher,publisherSession,install,purpose,digest);
  return new Device(install,nonce,digest);
 }
 static String consume(Connection c,Device d,UUID owner,UUID session,String purpose)throws SQLException{
  lock(c,"SELECT id FROM identity_users WHERE id=? FOR SHARE",owner);
  lock(c,"SELECT id FROM identity_sessions WHERE id=? FOR SHARE",session);
  lock(c,"SELECT install_id FROM "+S+"device WHERE install_id=? FOR UPDATE",d.install);
  lock(c,"SELECT id FROM "+S+"nonce WHERE id=? FOR UPDATE",d.nonce);
  if(!yes(one(c,"SELECT status='ACTIVE' FROM identity_users WHERE id=?",owner))||!yes(one(c,"SELECT user_id=? AND revoked_at IS NULL AND access_expires_at>clock_timestamp() FROM identity_sessions WHERE id=?",owner,session)))return "AUTH";
  int n=update(c,"""
   UPDATE r2_research.nonce n SET consumed=true FROM r2_research.device d
   WHERE n.id=? AND n.owner_id=? AND n.session_id=? AND n.install_id=? AND n.purpose=? AND n.digest=?
   AND n.install_id=d.install_id AND d.owner_id=n.owner_id AND d.epoch=n.epoch AND NOT d.revoked
   AND NOT n.consumed AND n.expires_at>clock_timestamp()
   """,d.nonce,owner,session,d.install,purpose,d.digest);
  if(n!=1)return "STALE";
  update(c,"INSERT INTO "+S+"issued VALUES (?,?)",d.nonce,d.digest);
  return "OK";
 }
 @Test void durableNonceSingleWinnerAndRollback()throws Exception{
  Device d=newDevice("TIME_ANCHOR");
  try(Connection c=connection()){assertEquals("OK",consume(c,d,publisher,publisherSession,"TIME_ANCHOR"));c.rollback();}
  ExecutorService pool=Executors.newSingleThreadExecutor();
  try(Connection c=connection()){
   assertEquals("OK",consume(c,d,publisher,publisherSession,"TIME_ANCHOR"));
   Future<String> f=pool.submit(()->{try(Connection other=connection()){String x=consume(other,d,publisher,publisherSession,"TIME_ANCHOR");other.commit();return x;}});
   c.commit();assertEquals("STALE",f.get(10,TimeUnit.SECONDS));
  }finally{pool.shutdownNow();}
  assertEquals(1,count("SELECT count(*) FROM "+S+"issued WHERE nonce_id=?",d.nonce));
 }
 @Test void nonceOwnerPurposeEpochAndExpiry()throws Exception{
  Device d=newDevice("ENTITLEMENT");
  try(Connection c=connection()){
   assertEquals("STALE",consume(c,d,editor,editorSession,"ENTITLEMENT"));
   assertEquals("STALE",consume(c,d,publisher,publisherSession,"TIME_ANCHOR"));
   update(c,"UPDATE "+S+"device SET epoch=2,revoked=true WHERE install_id=?",d.install);
   assertEquals("STALE",consume(c,d,publisher,publisherSession,"ENTITLEMENT"));c.rollback();
  }
  try(Connection c=connection()){
   update(c,"UPDATE "+S+"nonce SET expires_at=now()-interval '1 second' WHERE id=?",d.nonce);
   assertEquals("STALE",consume(c,d,publisher,publisherSession,"ENTITLEMENT"));c.rollback();
  }
  assertEquals(0,count("SELECT count(*) FROM "+S+"issued WHERE nonce_id=?",d.nonce));
 }
 @Test void rightsDutyRevokedBeforePublication()throws Exception{
  try(Connection c=connection()){update(c,"UPDATE identity_users SET role='USER' WHERE id=?",rightsActor);assertEquals("RIGHTS_STALE",publish(c,publisher,publisherSession,u()));c.rollback();}
 }
 @Test void concurrentRightsWriterRollbackPreservesApproval()throws Exception{
  ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<Integer> pid=new CompletableFuture<>();
  try(Connection c=connection()){
   assertEquals("OK",fence(c,rightsActor,rightsSession,"RIGHTS"));
   int blocker=((Number)one(c,"SELECT pg_backend_pid()")).intValue();
   update(c,"INSERT INTO "+S+"rights(id,draft_id,actor,content_digest,status,allowed) VALUES (?,?,?,?,'RESTRICTED',false)",u(),draft,rightsActor,content);
   Future<String> f=pool.submit(()->{try(Connection other=connection()){
    pid.complete(((Number)one(other,"SELECT pg_backend_pid()")).intValue());
    String result=publish(other,publisher,publisherSession,u());other.rollback();return result;}});
   int waiter=pid.get(3,TimeUnit.SECONDS);long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);boolean blocked=false;
   while(System.nanoTime()<until){if(j.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiter)){blocked=true;break;}Thread.sleep(20);}
   assertTrue(blocked,"expected common draft lock");c.rollback();assertEquals("OK",f.get(15,TimeUnit.SECONDS));
  }finally{pool.shutdownNow();}
  assertEquals(0,count("SELECT count(*) FROM "+S+"publication"));
 }
}
