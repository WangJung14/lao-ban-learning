package com.laoban;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.infrastructure.persistence.JdbcReleaseSearchProjection;
import com.laoban.offline.infrastructure.JdbcOfflinePackageRepository;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static com.laoban.CF06PostgresResearchTest.*;
import static org.junit.jupiter.api.Assertions.*;

// Research only. Uses CF06 real V1--V30 baseline and separate disposable schema.
// The verified manifest pins are synthetic, not actual editorial approval.
class D1PublicationFenceTest {
 static final String S="d1_research.";
 static String content, reviewSet, validation, context, policy;
 static JsonNode policyVersions;
 static String canonicalHash(Object value)throws Exception {
  return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Parity.parse(new ObjectMapper().writeValueAsBytes(value))));
 }
 static String hash(String s) throws Exception {
  return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
 }
 @BeforeAll static void start() throws Exception {
  CF06PostgresResearchTest.setup();
  JsonNode m=new ObjectMapper().readTree(Files.readString(Path.of(System.getProperty("d1.manifest"))));
  assertEquals(2,m.path("schemaVersion").asInt());
  content=m.path("contentDigest").asText();reviewSet=m.path("reviewSetDigest").asText();
  validation=m.path("validationDigest").asText();context=m.path("contextDigest").asText();
  // The manifest pins are independently generated/checked by D1 manifest CI step.
  policyVersions=m.path("policyVersions");
  policy=canonicalHash(Map.of("purpose","LEARNING_POLICY_V2_R1","policyVersions",policyVersions));
  for(String pin:List.of(content,reviewSet,validation,context,policy))assertTrue(pin.matches("[0-9a-f]{64}"));
  j.execute("CREATE SCHEMA d1_research");
  j.execute("""
   CREATE TABLE d1_research.draft(
    id uuid PRIMARY KEY, level_id uuid NOT NULL REFERENCES levels(id),
    catalog_release uuid NOT NULL REFERENCES catalog_release_seals(release_id),
    catalog_digest text NOT NULL, reviewer uuid NOT NULL REFERENCES identity_users(id),
    editor uuid NOT NULL REFERENCES identity_users(id), version bigint NOT NULL CHECK(version>0),
    content_digest text NOT NULL, context_digest text NOT NULL, policy_digest text NOT NULL,
    closed boolean NOT NULL DEFAULT false, CHECK(reviewer<>editor))
   """);
  j.execute("CREATE UNIQUE INDEX d1_one_open ON d1_research.draft(level_id) WHERE NOT closed");
  j.execute("""
   CREATE TABLE d1_research.review_decision(
    seq bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    draft_id uuid NOT NULL REFERENCES d1_research.draft(id), version bigint NOT NULL,
    reviewer uuid NOT NULL REFERENCES identity_users(id),
    content_digest text NOT NULL, context_digest text NOT NULL, policy_digest text NOT NULL,
    review_set text NOT NULL, validation_digest text NOT NULL, approved boolean NOT NULL)
   """);
  j.execute("""
   CREATE TABLE d1_research.publication(
    id uuid PRIMARY KEY, draft_id uuid NOT NULL UNIQUE REFERENCES d1_research.draft(id),
    level_id uuid NOT NULL REFERENCES levels(id), catalog_release uuid NOT NULL REFERENCES catalog_release_seals(release_id),
    version bigint NOT NULL, content_digest text NOT NULL, context_digest text NOT NULL,
    policy_digest text NOT NULL, review_set text NOT NULL, validation_digest text NOT NULL,
    rights_pin text NOT NULL, review_seq bigint NOT NULL REFERENCES d1_research.review_decision(seq))
   """);
  j.execute("CREATE TABLE d1_research.active(level_id uuid PRIMARY KEY REFERENCES levels(id), publication_id uuid NOT NULL UNIQUE REFERENCES d1_research.publication(id), activation_sequence bigint NOT NULL CHECK(activation_sequence>0))");
  j.execute("CREATE TABLE d1_research.receipt(draft_id uuid NOT NULL REFERENCES d1_research.draft(id),actor uuid NOT NULL REFERENCES identity_users(id),request_id uuid NOT NULL,payload_digest text NOT NULL,publication_id uuid NOT NULL REFERENCES d1_research.publication(id),PRIMARY KEY(draft_id,actor,request_id))");
  j.execute("CREATE TABLE d1_research.audit(publication_id uuid PRIMARY KEY REFERENCES d1_research.publication(id),actor uuid NOT NULL REFERENCES identity_users(id))");
  j.execute("CREATE TABLE d1_research.outbox(publication_id uuid PRIMARY KEY REFERENCES d1_research.publication(id))");
  j.execute("""
   CREATE TABLE d1_research.r1_binding(
    draft_id uuid PRIMARY KEY REFERENCES d1_research.draft(id),
    learning_release_id uuid NOT NULL UNIQUE, rights_decision_id uuid NOT NULL,
    approval_id uuid NOT NULL, reviewer_id uuid NOT NULL REFERENCES identity_users(id),
    validation_report_digest text NOT NULL, validation_digest text NOT NULL,
    combined_rights_digest text NOT NULL, rights_allowed boolean NOT NULL,
    approval_active boolean NOT NULL)
   """);

 }
 @AfterAll static void finish(){CF06PostgresResearchTest.end();}
 record D(F base,UUID reviewer,UUID reviewerSession,UUID draft){}
 record Request(UUID id,long version,UUID expectedActive,String content,String context,String policy,String review,String validation,String rights){
  String payload()throws Exception {return hash(String.join("|","D1-PUBLISH-V2",Long.toString(version),String.valueOf(expectedActive),content,context,policy,review,validation,rights));}
 }
 static D fixtureD()throws Exception {
  F f=fixture();UUID reviewer=u(),reviewerSession=u(),draft=u();
  j.update("INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at) VALUES (?,?,'fixture','ADMIN','ACTIVE',now())",reviewer,reviewer+"@example.test");
  j.update("INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at) VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')",reviewerSession,reviewer,u());
  // Activate real managed catalog using actual V22/V25/V26/V29 guards.
  // No triggers disabled; projection is built by the existing Java repository.
  new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(s->{
   j.update("INSERT INTO content_level_drafts(release_id,level_id,name,description,sort_order) VALUES (?,?,'Fixture','',0)",f.release(),f.level());
   j.update("UPDATE content_level_drafts SET closed_at=now() WHERE release_id=?",f.release());
   new JdbcReleaseSearchProjection(j,new ObjectMapper()).buildProjection(f.release());
   j.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?",f.release());
  });
  assertEquals(1,count("SELECT count(*) FROM offline_release_eligible WHERE release_id=? AND content_digest=?",f.release(),HASH));
  j.update("INSERT INTO "+S+"draft(id,level_id,catalog_release,catalog_digest,reviewer,editor,version,content_digest,context_digest,policy_digest) VALUES (?,?,?,?,?,?,7,?,?,?)",draft,f.level(),f.release(),HASH,reviewer,f.actor(),content,context,policy);
  D d=new D(f,reviewer,reviewerSession,draft);
  try(Connection c=connection()){assertEquals("OK",reviewCommand(c,d,true,7,content,context,policy,reviewSet,validation));c.commit();}
  return d;
 }
 // Identity rows sorted by database UUID order (not Java UUID.compareTo).
 // Lock all associations' asset IDs, not just defaults or distinct blob hashes.
 static void fenceD(Connection c,D d)throws SQLException {fenceD(c,d,d.base.session());}
 static void fenceD(Connection c,D d,UUID session)throws SQLException {
  F f=d.base;
  try(var p=prepared(c,"SELECT id FROM identity_users WHERE id IN (?,?) ORDER BY id FOR SHARE",f.actor(),d.reviewer);var rs=p.executeQuery()){
   int n=0;while(rs.next())n++;assertEquals(2,n);
  }
  lock(c,"SELECT id FROM identity_sessions WHERE id=? FOR SHARE",session);
  lock(c,"SELECT id FROM curriculums WHERE id=? FOR SHARE",f.curriculum());
  lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level());
  lock(c,"SELECT id FROM catalog_releases WHERE id=? FOR UPDATE",f.release());
  lock(c,"SELECT id FROM "+S+"draft WHERE id=? FOR UPDATE",d.draft);
  try(var p=prepared(c,"SELECT a.id FROM media_assets a WHERE EXISTS (SELECT 1 FROM offline_release_media m WHERE m.release_id=? AND m.asset_id=a.id) ORDER BY a.id FOR UPDATE",f.release());var rs=p.executeQuery()){while(rs.next()){}}
 }
 static String rights(Connection c,D d)throws Exception {
  F f=d.base;
  Object text=one(c,"SELECT text_decision_id FROM offline_release_eligible WHERE release_id=? AND level_id=? AND content_digest=?",f.release(),f.level(),HASH);
  if(text==null)return null;
  StringBuilder b=new StringBuilder(f.release()+":"+HASH+":"+text+"\n");
  try(var p=prepared(c,"SELECT asset_id,row_version,decision_id,allowed,format,sha256,size_bytes FROM offline_release_asset_policy WHERE release_id=? ORDER BY asset_id",f.release());var rs=p.executeQuery()){
   int n=0;
   while(rs.next()){
    if(!rs.getBoolean("allowed")||rs.getObject("decision_id")==null)return null;
    b.append(rs.getObject("asset_id")).append(':').append(rs.getLong("row_version")).append(':').append(rs.getObject("decision_id")).append(':').append(rs.getString("format")).append(':').append(rs.getString("sha256")).append(':').append(rs.getLong("size_bytes")).append('\n');n++;
   }
   if(n==0)return null;
  }
  return hash(b.toString());
 }
 static Request req(D d)throws Exception {
  try(Connection c=connection()){String pin=rights(c,d);assertNotNull(pin);c.rollback();return new Request(u(),7,null,content,context,policy,reviewSet,validation,pin);}
 }
 static void review(Connection c,D d,boolean approved,long v,String cd,String cx,String pol,String rs,String vd)throws SQLException{
  update(c,"INSERT INTO "+S+"review_decision(draft_id,version,reviewer,content_digest,context_digest,policy_digest,review_set,validation_digest,approved) VALUES (?,?,?,?,?,?,?,?,?)",d.draft,v,d.reviewer,cd,cx,pol,rs,vd,approved);
 }
 static String reviewCommand(Connection c,D d,boolean approved,long v,String cd,String cx,String pol,String rs,String vd)throws SQLException{
  fenceD(c,d,d.reviewerSession);
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",d.reviewer)))return "REVIEWER";
  if(!yes(one(c,"SELECT revoked_at IS NULL AND access_expires_at>clock_timestamp() AND user_id=? FROM identity_sessions WHERE id=?",d.reviewer,d.reviewerSession)))return "REVIEWER_SESSION";
  if(!yes(one(c,"SELECT NOT closed AND version=? AND reviewer=? AND editor<>reviewer AND content_digest=? AND context_digest=? AND policy_digest=? FROM "+S+"draft WHERE id=?",v,d.reviewer,cd,cx,pol,d.draft)))return "DRAFT_STALE";
  // Caller is trusted validation/authoring server in this isolated probe.
  review(c,d,approved,v,cd,cx,pol,rs,vd);return "OK";
 }
 static String editCommand(Connection c,D d,long v,String cd)throws SQLException{
  fenceD(c,d);String auth=authorized(c,d);if(!auth.equals("OK"))return auth;
  return update(c,"UPDATE "+S+"draft SET version=version+1,content_digest=? WHERE id=? AND version=? AND NOT closed",cd,d.draft,v)==1?"OK":"DRAFT_STALE";
 }
 static String authorized(Connection c,D d)throws SQLException {
  F f=d.base;
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",f.actor())))return "ACTOR";
  if(!yes(one(c,"SELECT revoked_at IS NULL AND access_expires_at>clock_timestamp() AND user_id=? FROM identity_sessions WHERE id=?",f.actor(),f.session())))return "SESSION";
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",d.reviewer)))return "REVIEWER";
  if(!yes(one(c,"SELECT reviewer=? AND editor=? AND level_id=? AND catalog_release=? AND catalog_digest=? FROM "+S+"draft WHERE id=?",d.reviewer,f.actor(),f.level(),f.release(),HASH,d.draft)))return "SCOPE";
  return "OK";
 }
 static String publishD(Connection c,D d,Request q,boolean fault)throws Exception {
  fenceD(c,d);
  String auth=authorized(c,d);if(!auth.equals("OK"))return auth;
  F f=d.base;
  // Receipt is historical command result, not an entitlement. Require live auth
  // and current dependency/rights even for replay; never create new side effects.
  String pin=rights(c,d);if(pin==null)return "CATALOG_RIGHTS";
  if(!pin.equals(q.rights))return "RIGHTS_STALE";
  Object previous=one(c,"SELECT payload_digest FROM "+S+"receipt WHERE draft_id=? AND actor=? AND request_id=?",d.draft,f.actor(),q.id);
  if(previous!=null)return previous.equals(q.payload())?"REPLAY":"CONFLICT";
  if(!yes(one(c,"SELECT NOT closed AND version=? AND content_digest=? AND context_digest=? AND policy_digest=? FROM "+S+"draft WHERE id=?",q.version,q.content,q.context,q.policy,d.draft)))return "DRAFT_STALE";
  if(!Objects.equals(q.expectedActive,one(c,"SELECT publication_id FROM "+S+"active WHERE level_id=?",f.level())))return "ACTIVE_STALE";
  Object seq=one(c,"""
   SELECT seq FROM (SELECT * FROM d1_research.review_decision WHERE draft_id=? ORDER BY seq DESC LIMIT 1) r
   WHERE r.approved AND version=? AND reviewer=? AND content_digest=? AND context_digest=? AND policy_digest=? AND review_set=? AND validation_digest=?
   """,d.draft,q.version,d.reviewer,q.content,q.context,q.policy,q.review,q.validation);
  if(seq==null)return "REVIEW_STALE";
  UUID p=u();
  update(c,"INSERT INTO "+S+"publication VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",p,d.draft,f.level(),f.release(),q.version,q.content,q.context,q.policy,q.review,q.validation,pin,seq);
  update(c,"UPDATE "+S+"draft SET closed=true WHERE id=?",d.draft);
  update(c,"INSERT INTO "+S+"active VALUES (?,?,1) ON CONFLICT(level_id) DO UPDATE SET publication_id=EXCLUDED.publication_id,activation_sequence=d1_research.active.activation_sequence+1",f.level(),p);
  update(c,"INSERT INTO "+S+"receipt VALUES (?,?,?,?,?)",d.draft,f.actor(),q.id,q.payload(),p);
  update(c,"INSERT INTO "+S+"audit VALUES (?,?)",p,f.actor());
  update(c,"INSERT INTO "+S+"outbox VALUES (?)",p);
  if(fault)throw new SQLException("injected failure before commit");
  return "OK";
 }
 static String runD(D d,Request q,boolean fault)throws Exception {
  try(Connection c=connection()){
   try{String out=publishD(c,d,q,fault);c.commit();return out;}
   catch(Exception e){c.rollback();throw e;}
  }
 }
 static void assertEffects(D d,int n){
  assertEquals(n,count("SELECT count(*) FROM "+S+"publication WHERE draft_id=?",d.draft));
  assertEquals(n,count("SELECT count(*) FROM "+S+"receipt WHERE draft_id=?",d.draft));
  assertEquals(n,count("SELECT count(*) FROM "+S+"active WHERE level_id=?",d.base.level()));
  assertEquals(n,count("SELECT count(*) FROM "+S+"draft WHERE id=? AND closed",d.draft));
  for(String t:List.of("audit","outbox"))assertEquals(n,count("SELECT count(*) FROM "+S+t+" e JOIN "+S+"publication p ON p.id=e.publication_id WHERE p.draft_id=?",d.draft));
 }
 @FunctionalInterface interface Writer{void apply(Connection c)throws Exception;}
 @FunctionalInterface interface Operation{String apply(Connection c)throws Exception;}
 static String raceD(D d,Request q,Writer first,boolean commit)throws Exception{return raceOp(first,commit,c->publishD(c,d,q,false));}
 static String raceOp(Writer first,boolean commit,Operation second)throws Exception{
  ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<Integer> pid=new CompletableFuture<>();
  try(Connection h=connection()){
   int blocker=((Number)one(h,"SELECT pg_backend_pid()")).intValue();first.apply(h);
   Future<String> result=pool.submit(()->{try(Connection c=connection()){pid.complete(((Number)one(c,"SELECT pg_backend_pid()")).intValue());String out=second.apply(c);c.commit();return out;}});
   int waiting=pid.get(3,TimeUnit.SECONDS);long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);boolean seen=false;
   while(System.nanoTime()<until){if(j.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting)){seen=true;break;}Thread.sleep(20);}
   assertTrue(seen,"expected PostgreSQL blocking relationship");
   if(commit)h.commit();else h.rollback();
   return result.get(10,TimeUnit.SECONDS);
  }finally{pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);}
 }
 @Test void actualActiveManagedCatalogAndManifestPins()throws Exception{
  D d=fixtureD();Request q=req(d);assertEquals("OK",runD(d,q,false));assertEffects(d,1);
  assertEquals(content,oneValue("SELECT content_digest FROM "+S+"publication WHERE draft_id=?",d.draft));
  assertEquals(validation,oneValue("SELECT validation_digest FROM "+S+"publication WHERE draft_id=?",d.draft));
 }
 static String oneValue(String sql,Object arg){return j.queryForObject(sql,String.class,arg);}
 @Test void reviewRejectionWins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("REVIEW_STALE",raceD(d,q,c->assertEquals("OK",reviewCommand(c,d,false,7,content,context,policy,reviewSet,validation)),true));assertEffects(d,0);
 }
 @Test void newReviewSameVersionDifferentDigestWins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("REVIEW_STALE",raceD(d,q,c->assertEquals("OK",reviewCommand(c,d,true,7,content,context,policy,OTHER,validation)),true));assertEffects(d,0);
 }
 @Test void editWins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("DRAFT_STALE",raceD(d,q,c->assertEquals("OK",editCommand(c,d,7,OTHER)),true));assertEffects(d,0);
 }
 @Test void reviewRollbackPreservesPrevious()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("OK",raceD(d,q,c->{fenceD(c,d);review(c,d,false,7,content,context,policy,reviewSet,validation);},false));assertEffects(d,1);
 }
 @Test void exactValidationAndContextPins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("REVIEW_STALE",runD(d,new Request(q.id,7,null,content,context,policy,reviewSet,OTHER,q.rights),false));
  assertEquals("DRAFT_STALE",runD(d,new Request(q.id,7,null,content,OTHER,policy,reviewSet,validation,q.rights),false));
  assertEquals("DRAFT_STALE",runD(d,new Request(q.id,7,null,content,context,OTHER,reviewSet,validation,q.rights),false));assertEffects(d,0);
 }
 @Test void exactActiveCas()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("ACTIVE_STALE",runD(d,new Request(q.id,7,u(),content,context,policy,reviewSet,validation,q.rights),false));assertEffects(d,0);
 }
 @Test void sameRequestConcurrentReplay()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("REPLAY",raceD(d,q,c->assertEquals("OK",publishD(c,d,q,false)),true));assertEffects(d,1);
  assertEquals("CONFLICT",runD(d,new Request(q.id,7,null,OTHER,context,policy,reviewSet,validation,q.rights),false));assertEffects(d,1);
 }
 @Test void differentRequestSingleWinner()throws Exception{
  D d=fixtureD();Request a=req(d),b=req(d);
  assertEquals("DRAFT_STALE",raceD(d,b,c->assertEquals("OK",publishD(c,d,a,false)),true));assertEffects(d,1);
 }
 @Test void replayAfterSessionRevocationDenied()throws Exception{
  D d=fixtureD();Request q=req(d);assertEquals("OK",runD(d,q,false));
  j.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=?",d.base.session());
  assertEquals("SESSION",runD(d,q,false));assertEffects(d,1);
 }
 @Test void reviewerDemotionWins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("REVIEWER",raceD(d,q,c->update(c,"UPDATE identity_users SET role='USER' WHERE id=?",d.reviewer),true));assertEffects(d,0);
 }
 @Test void catalogRetirementWins()throws Exception{
  D d=fixtureD();Request q=req(d);F f=d.base;
  assertEquals("CATALOG_RIGHTS",raceD(d,q,c->{lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level());update(c,"UPDATE catalog_releases SET status='RETIRED' WHERE id=?",f.release());},true));assertEffects(d,0);
 }
 @Test void textRightsRenewalInvalidatesExactDecisionPin()throws Exception{
  D d=fixtureD();Request q=req(d);F f=d.base;
  assertEquals("RIGHTS_STALE",raceD(d,q,c->{lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level());lock(c,"SELECT id FROM catalog_releases WHERE id=? FOR UPDATE",f.release());update(c,"INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id) VALUES (?,?,?,'CLEARED',true,'fixture','new decision',?)",u(),f.release(),HASH,f.actor());},true));assertEffects(d,0);
 }
 @Test void offlineMediaDecisionRevocationWins()throws Exception{
  D d=fixtureD();Request q=req(d);F f=d.base;
  assertEquals("CATALOG_RIGHTS",raceD(d,q,c->{lock(c,"SELECT id FROM media_assets WHERE id=? FOR UPDATE",f.asset());update(c,"INSERT INTO offline_media_decisions(id,asset_id,asset_row_version,allowed,evidence_reference,actor_id) SELECT ?,id,row_version,false,'fixture revoke',? FROM media_assets WHERE id=?",u(),f.actor(),f.asset());},true));assertEffects(d,0);
 }
 @Test void offlineMediaRenewalInvalidatesExactDecisionPin()throws Exception{
  D d=fixtureD();Request q=req(d);F f=d.base;
  assertEquals("RIGHTS_STALE",raceD(d,q,c->{lock(c,"SELECT id FROM media_assets WHERE id=? FOR UPDATE",f.asset());update(c,"INSERT INTO offline_media_decisions(id,asset_id,asset_row_version,allowed,evidence_reference,actor_id) SELECT ?,id,row_version,true,'fixture renewed',? FROM media_assets WHERE id=?",u(),f.actor(),f.asset());},true));assertEffects(d,0);
 }
 @Test void archiveCurriculumWins()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("CATALOG_RIGHTS",raceD(d,q,c->update(c,"UPDATE curriculums SET archived=true WHERE id=?",d.base.curriculum()),true));assertEffects(d,0);
 }
 @Test void rollbackAndRetry()throws Exception{
  D d=fixtureD();Request q=req(d);assertThrows(SQLException.class,()->runD(d,q,true));assertEffects(d,0);
  assertEquals("OK",runD(d,q,false));assertEffects(d,1);
 }
 @Test void backendDeathBeforeCommit()throws Exception{
  D d=fixtureD();Request q=req(d);
  try(Connection c=connection()){
   int pid=((Number)one(c,"SELECT pg_backend_pid()")).intValue();assertEquals("OK",publishD(c,d,q,false));
   assertTrue(j.queryForObject("SELECT pg_terminate_backend(?)",Boolean.class,pid));assertThrows(SQLException.class,c::commit);
  }
  assertEffects(d,0);assertEquals("OK",runD(d,q,false));assertEffects(d,1);
 }
 @Test void directRightsInsertWaitsOnActualFkLock()throws Exception{
  D d=fixtureD();Request q=req(d);F f=d.base;ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<Integer> pid=new CompletableFuture<>();
  try(Connection h=connection()){
   int blocker=((Number)one(h,"SELECT pg_backend_pid()")).intValue();assertEquals("OK",publishD(h,d,q,false));
   Future<Integer> writer=pool.submit(()->{try(Connection c=connection()){pid.complete(((Number)one(c,"SELECT pg_backend_pid()")).intValue());int n=update(c,"INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id) VALUES (?,?,?,'RESTRICTED',false,'fixture','revoked',?)",u(),f.release(),HASH,f.actor());c.commit();return n;}});
   int waiting=pid.get(3,TimeUnit.SECONDS);long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);boolean seen=false;
   while(System.nanoTime()<until){if(j.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting)){seen=true;break;}Thread.sleep(20);}
   assertTrue(seen);h.commit();assertEquals(1,writer.get(10,TimeUnit.SECONDS));
  }finally{pool.shutdownNow();}
  assertEffects(d,1);assertEquals("CATALOG_RIGHTS",runD(d,q,false)); // historical release remains; no stale replay/delivery
 }
 @Test void independentLevelsProgress()throws Exception{
  D a=fixtureD(),b=fixtureD();Request q=req(b);ExecutorService pool=Executors.newSingleThreadExecutor();
  try(Connection h=connection()){fenceD(h,a);assertEquals("OK",pool.submit(()->runD(b,q,false)).get(5,TimeUnit.SECONDS));h.rollback();}finally{pool.shutdownNow();}
  assertEffects(a,0);assertEffects(b,1);
 }
 @Test void publishWinsAgainstGuardedEdit()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("DRAFT_STALE",raceOp(c->assertEquals("OK",publishD(c,d,q,false)),true,c->editCommand(c,d,7,OTHER)));assertEffects(d,1);
 }
 @Test void publishWinsAgainstGuardedReview()throws Exception{
  D d=fixtureD();Request q=req(d);
  assertEquals("DRAFT_STALE",raceOp(c->assertEquals("OK",publishD(c,d,q,false)),true,c->reviewCommand(c,d,false,7,content,context,policy,reviewSet,validation)));assertEffects(d,1);
  assertEquals(1,count("SELECT count(*) FROM "+S+"review_decision WHERE draft_id=?",d.draft));
 }
 @Test void revokedReviewerSessionCannotCreateDecision()throws Exception{
  D d=fixtureD();j.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=?",d.reviewerSession);
  try(Connection c=connection()){assertEquals("REVIEWER_SESSION",reviewCommand(c,d,false,7,content,context,policy,reviewSet,validation));c.rollback();}
  assertEquals(1,count("SELECT count(*) FROM "+S+"review_decision WHERE draft_id=?",d.draft));
  // Historical approval remains valid while reviewer role active; session needed
  // to create new review, not to keep already committed review valid.
  assertEquals("OK",runD(d,req(d),false));assertEffects(d,1);
 }
 @Test void replacementPublicationExactActiveAndMonotonicActivation()throws Exception{
  D a=fixtureD();Request qa=req(a);assertEquals("OK",runD(a,qa,false));
  UUID prior=j.queryForObject("SELECT publication_id FROM "+S+"active WHERE level_id=?",UUID.class,a.base.level());
  D b=new D(a.base,a.reviewer,a.reviewerSession,u());
  j.update("INSERT INTO "+S+"draft(id,level_id,catalog_release,catalog_digest,reviewer,editor,version,content_digest,context_digest,policy_digest) VALUES (?,?,?,?,?,?,7,?,?,?)",b.draft,b.base.level(),b.base.release(),HASH,b.reviewer,b.base.actor(),content,context,policy);
  try(Connection c=connection()){assertEquals("OK",reviewCommand(c,b,true,7,content,context,policy,reviewSet,validation));c.commit();}
  Request qb=req(b);assertEquals("ACTIVE_STALE",runD(b,qb,false));
  assertEquals("OK",runD(b,new Request(qb.id,7,prior,content,context,policy,reviewSet,validation,qb.rights),false));
  assertEquals(2L,j.queryForObject("SELECT activation_sequence FROM "+S+"active WHERE level_id=?",Long.class,a.base.level()));
  assertNotEquals(prior,j.queryForObject("SELECT publication_id FROM "+S+"active WHERE level_id=?",UUID.class,a.base.level()));
  assertEquals(2,count("SELECT count(*) FROM "+S+"publication WHERE level_id=?",a.base.level()));
  assertEquals("REPLAY",runD(a,qa,false)); // historical receipt only, not active entitlement
 }
 // R1 research adapter: exact catalog v1 identity from actual locked rows,
 // distinct learning rights and validation decision pins. This still does not
 // persist or validate the full per-item Learning ledger (R2).
 record R1Pins(String report,String approval,String combined){}
 static R1Pins r1Pins(D d,String catalog,UUID release,UUID rightsDecision,UUID approvalId)throws Exception{
  String learning=canonicalHash(Map.of("purpose","LEARNING_RIGHTS_V2_R1","learningReleaseId",release.toString(),"contentDigest",content,"decisionId",rightsDecision.toString(),"status","CLEARED","offlineAllowed",true));
  String combined=canonicalHash(Map.of("catalog",catalog,"companion",learning));
  Map<String,Object> report=new HashMap<>();
  report.put("purpose","LEARNING_VALIDATION_REPORT_V2_R1");
  report.put("draftId",d.draft.toString());report.put("draftVersion",7);
  report.put("dependency",Map.of("levelId",d.base.level().toString(),"releaseId",d.base.release().toString(),"contentDigest",HASH));
  report.put("contextDigest",context);report.put("learningReleaseId",release.toString());
  report.put("contentDigest",content);report.put("reviewSetDigest",reviewSet);
  report.put("policyVersions",policyVersions);report.put("policyDigest",policy);
  report.put("catalogRightsDigest",catalog);report.put("learningRightsDigest",learning);report.put("rightsDigest",combined);
  String rd=canonicalHash(report);
  String ad=canonicalHash(Map.of("purpose","LEARNING_VALIDATION_APPROVAL_V2_R1","decisionId",approvalId.toString(),"reviewerId",d.reviewer.toString(),"result","APPROVED","active",true,"validationReportDigest",rd));
  return new R1Pins(rd,ad,combined);
 }
 static Request prepareR1(D d)throws Exception{
  try(Connection c=connection()){
   fenceD(c,d,d.reviewerSession);
   String cat=rights(c,d);assertNotNull(cat);
   UUID release=u(),decision=u(),approval=u();
   R1Pins p=r1Pins(d,cat,release,decision,approval);
   update(c,"INSERT INTO "+S+"r1_binding VALUES (?,?,?,?,?,?,?,?,true,true)",d.draft,release,decision,approval,d.reviewer,p.report,p.approval,p.combined);
   assertEquals("OK",reviewCommand(c,d,true,7,content,context,policy,reviewSet,p.approval));
   c.commit();return new Request(u(),7,null,content,context,policy,reviewSet,p.approval,cat);
  }
 }
 static String publishR1(D d,Request q)throws Exception{
  try(Connection c=connection()){
   fenceD(c,d);String auth=authorized(c,d);if(!auth.equals("OK"))return auth;
   String cat=rights(c,d);if(cat==null)return "CATALOG_RIGHTS";
   try(var p=prepared(c,"SELECT * FROM "+S+"r1_binding WHERE draft_id=? FOR UPDATE",d.draft);var rs=p.executeQuery()){
    if(!rs.next()||!rs.getBoolean("rights_allowed")||!rs.getBoolean("approval_active")||!d.reviewer.equals(rs.getObject("reviewer_id")))return "R1_STALE";
    R1Pins fresh=r1Pins(d,cat,rs.getObject("learning_release_id",UUID.class),rs.getObject("rights_decision_id",UUID.class),rs.getObject("approval_id",UUID.class));
    if(!fresh.report.equals(rs.getString("validation_report_digest"))||!fresh.approval.equals(rs.getString("validation_digest"))||!fresh.combined.equals(rs.getString("combined_rights_digest"))||!fresh.approval.equals(q.validation))return "R1_STALE";
   }
   String result=publishD(c,d,q,false);c.commit();return result;
  }
 }
 @Test void r1CatalogPinMatchesExistingRepository()throws Exception{
  D d=fixtureD();
  String actual=new JdbcOfflinePackageRepository(j,new ObjectMapper()).policy(d.base.release()).orElseThrow().rightsDigest();
  assertEquals(actual,req(d).rights);
 }
 @Test void r1CanonicalApprovalBindsActualCatalogPin()throws Exception{
  D d=fixtureD();Request q=prepareR1(d);
  assertEquals("OK",publishR1(d,q));assertEffects(d,1);
  assertEquals(q.validation,oneValue("SELECT validation_digest FROM "+S+"publication WHERE draft_id=?",d.draft));
  assertNotEquals(q.validation,oneValue("SELECT validation_report_digest FROM "+S+"r1_binding WHERE draft_id=?",d.draft));
 }
 @Test void r1LearningRightsRenewalInvalidatesReport()throws Exception{
  D d=fixtureD();Request q=prepareR1(d);
  try(Connection c=connection()){fenceD(c,d);update(c,"UPDATE "+S+"r1_binding SET rights_decision_id=? WHERE draft_id=?",u(),d.draft);c.commit();}
  assertEquals("R1_STALE",publishR1(d,q));assertEffects(d,0);
 }
 @Test void r1CatalogRenewalEvenWithRefreshedClientPinInvalidatesReport()throws Exception{
  D d=fixtureD();Request q=prepareR1(d);F f=d.base;
  try(Connection c=connection()){fenceD(c,d);update(c,"INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id) VALUES (?,?,?,'CLEARED',true,'fixture','renewed',?)",u(),f.release(),HASH,f.actor());c.commit();}
  String fresh=req(d).rights;
  assertNotEquals(q.rights,fresh);
  assertEquals("R1_STALE",publishR1(d,new Request(q.id,q.version,q.expectedActive,q.content,q.context,q.policy,q.review,q.validation,fresh)));assertEffects(d,0);
 }
}
