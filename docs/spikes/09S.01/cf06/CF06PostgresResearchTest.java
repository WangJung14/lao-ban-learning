package com.laoban;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

// Research-only. CI copies this into an isolated exact integration checkout, never production migrations.
class CF06PostgresResearchTest {
 static PostgreSQLContainer<?> pg;
 static DriverManagerDataSource ds;
 static JdbcTemplate j;
 static final String HASH="a".repeat(64), OTHER="b".repeat(64);
 static UUID u(){return UUID.randomUUID();}
 static final String SCHEMA="cf06_research";
 @BeforeAll static void setup() throws Exception {
  pg=new PostgreSQLContainer<>("postgres:17-alpine");pg.start();
  ds=new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
  j=new JdbcTemplate(ds);
  var flyway=Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();
  flyway.migrate();flyway.validate();
  assertEquals("30",flyway.info().current().getVersion().getVersion());
  assertEquals(30,j.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class));
  j.execute("CREATE SCHEMA "+SCHEMA);
  j.execute("""
   CREATE TABLE cf06_research.draft(
    id uuid PRIMARY KEY,level_id uuid NOT NULL REFERENCES levels(id),
    catalog_release uuid NOT NULL REFERENCES catalog_release_seals(release_id),
    catalog_digest varchar(64) NOT NULL,version bigint NOT NULL CHECK(version>0),
    reviewed_version bigint,closed boolean NOT NULL DEFAULT false,
    CHECK(reviewed_version IS NULL OR reviewed_version=version))
   """);
  j.execute("CREATE UNIQUE INDEX cf06_one_open ON cf06_research.draft(level_id) WHERE NOT closed");
  j.execute("""
   CREATE TABLE cf06_research.member(
    draft_id uuid REFERENCES cf06_research.draft(id),word_id uuid,revision_no integer NOT NULL,
    PRIMARY KEY(draft_id,word_id),FOREIGN KEY(word_id,revision_no) REFERENCES word_revisions(word_id,revision_no))
   """);
  j.execute("""
   CREATE TABLE cf06_research.receipt(
    draft_id uuid REFERENCES cf06_research.draft(id),request_id uuid,payload_digest varchar(64) NOT NULL,
    result_version bigint NOT NULL,PRIMARY KEY(draft_id,request_id))
   """);
  j.execute("""
   CREATE TABLE cf06_research.publication(
    draft_id uuid PRIMARY KEY REFERENCES cf06_research.draft(id),catalog_release uuid NOT NULL REFERENCES catalog_release_seals(release_id),
    version bigint NOT NULL,catalog_digest varchar(64) NOT NULL)
   """);
  j.execute("CREATE TABLE cf06_research.audit(id uuid PRIMARY KEY,draft_id uuid NOT NULL REFERENCES cf06_research.draft(id),action text NOT NULL)");
  j.execute("CREATE TABLE cf06_research.outbox(id uuid PRIMARY KEY,draft_id uuid NOT NULL REFERENCES cf06_research.draft(id))");
  j.execute("CREATE TABLE cf06_research.challenge(id uuid PRIMARY KEY,draft_id uuid NOT NULL REFERENCES cf06_research.draft(id),actor uuid NOT NULL REFERENCES identity_users(id),session_id uuid NOT NULL REFERENCES identity_sessions(id),consumed boolean NOT NULL DEFAULT false)");
  j.execute("CREATE TABLE cf06_research.grant_record(challenge_id uuid PRIMARY KEY REFERENCES cf06_research.challenge(id),draft_id uuid NOT NULL REFERENCES cf06_research.publication(draft_id),actor uuid NOT NULL REFERENCES identity_users(id))");
 }
 @AfterAll static void end(){if(pg!=null)pg.stop();}
 static List<Map<String,Object>> rows(String q,Object... a){return j.queryForList(q,a);}
 static int count(String q,Object... a){return j.queryForObject(q,Integer.class,a);}
 static void writeInventory() throws Exception {
  Path p=Path.of(System.getProperty("cf06.evidence","target/cf06-evidence"));Files.createDirectories(p);
  for(var e:Map.of(
   "flyway","SELECT installed_rank,version,description,type,checksum,success FROM flyway_schema_history ORDER BY installed_rank",
   "constraints","SELECT r.relname,c.conname,c.contype,pg_get_constraintdef(c.oid) AS definition FROM pg_constraint c JOIN pg_class r ON r.oid=c.conrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' ORDER BY r.relname,c.conname",
   "indexes","SELECT tablename,indexname,indexdef FROM pg_indexes WHERE schemaname='public' ORDER BY tablename,indexname",
   "triggers","SELECT r.relname,t.tgname,pg_get_triggerdef(t.oid) AS definition FROM pg_trigger t JOIN pg_class r ON r.oid=t.tgrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND NOT t.tgisinternal ORDER BY r.relname,t.tgname",
   "columns","SELECT table_name,column_name,data_type,is_nullable,character_maximum_length FROM information_schema.columns WHERE table_schema='public' ORDER BY table_name,ordinal_position",
   "views","SELECT viewname,definition FROM pg_views WHERE schemaname='public' ORDER BY viewname"
  ).entrySet()){
   List<Map<String,Object>> data=rows(e.getValue());Files.write(p.resolve(e.getKey()+".txt"),data.stream().map(Object::toString).toList());
   System.out.println("CF06_INVENTORY "+e.getKey()+"="+data.size());
  }
 }
 @Test void freshMigrationAndActualKeys() throws Exception {
  assertTrue(j.queryForObject("SHOW server_version",String.class).startsWith("17."));
  assertEquals(1,count("SELECT count(*) FROM flyway_schema_history WHERE version='27' AND success AND type='JDBC'"));
  assertEquals(1,count("SELECT count(*) FROM pg_constraint WHERE conrelid='release_words'::regclass AND contype='p' AND pg_get_constraintdef(oid)='PRIMARY KEY (release_id, word_id)'"));
  assertEquals(1,count("SELECT count(*) FROM pg_constraint WHERE conrelid='release_words'::regclass AND contype='f' AND pg_get_constraintdef(oid) LIKE 'FOREIGN KEY (word_id, revision_no) REFERENCES word_revisions%'"));
  assertEquals(0,count("SELECT count(*) FROM pg_index WHERE indrelid='release_words'::regclass AND indisunique AND indnkeyatts=3"));
  assertEquals(1,count("SELECT count(*) FROM pg_constraint WHERE conrelid='catalog_release_seals'::regclass AND contype='p' AND pg_get_constraintdef(oid)='PRIMARY KEY (release_id)'"));
  assertEquals(0,count("SELECT count(*) FROM pg_index WHERE indrelid='catalog_release_seals'::regclass AND indisunique AND indnkeyatts=2"));
  assertEquals(1,count("SELECT count(*) FROM pg_indexes WHERE schemaname='public' AND indexname='content_one_open_draft_per_level' AND indexdef LIKE '%WHERE (closed_at IS NULL)%'"));
  assertEquals(1,count("SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='word_revision_media' AND column_name='position' AND is_nullable='YES'"));
  assertEquals(300,j.queryForObject("SELECT character_maximum_length FROM information_schema.columns WHERE table_schema='public' AND table_name='word_revision_media' AND column_name='reading'",Integer.class));
  writeInventory();
  System.out.println("CF06_SERVER "+j.queryForObject("SHOW server_version",String.class));
 }
 record F(UUID actor,UUID session,UUID curriculum,UUID level,UUID release,UUID word,UUID draft,UUID asset){}
 static F fixture(){
  var f=new F(u(),u(),u(),u(),u(),u(),u(),u());UUID object=u();
  j.update("INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at) VALUES (?,?,'fixture','ADMIN','ACTIVE',now())",f.actor,f.actor+"@example.test");
  j.update("INSERT INTO identity_sessions(id,user_id,access_token_id,created_at,access_expires_at,refresh_expires_at) VALUES (?,?,?,now(),now()+interval '1 hour',now()+interval '1 day')",f.session,f.actor,u());
  j.update("INSERT INTO curriculums(id,name,version) VALUES (?,?,'1')",f.curriculum,f.curriculum.toString());
  j.update("INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES (?,?,'Fixture','',0)",f.level,f.curriculum);
  j.update("INSERT INTO catalog_releases(id,level_id,version,status) VALUES (?,?,'fixture','DRAFT')",f.release,f.level);
  j.update("INSERT INTO words(id) VALUES (?)",f.word);
  j.update("INSERT INTO media_objects(id,format,sha256,size_bytes) VALUES (?,'MP3',?,10)",object,java.util.HexFormat.of().formatHex(randomBytes()));
  j.update("INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,license_reference,created_by) VALUES (?,?,'AUDIO','NATIVE','fixture','fixture','fixture',?)",f.asset,object,f.actor);
  j.update("UPDATE media_assets SET review_status='APPROVED',reviewed_by=?,reviewed_at=now(),review_reason='fixture',rights_status='CLEARED',rights_by=?,rights_at=now(),rights_reason='fixture' WHERE id=?",f.actor,f.actor,f.asset);
  try(Connection c=connection()){
   update(c,"INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning) VALUES (?,1,'学','xué','Học','学','xue','hoc')",f.word);
   update(c,"INSERT INTO word_revision_media(id,word_id,revision_no,asset_id,media_type,reading,locale,is_default) VALUES (?,?,1,?,'AUDIO','xué','zh-CN',true)",u(),f.word,f.asset);
   update(c,"INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning) VALUES (?,2,'学','xué','Học mới','学','xue','hoc')",f.word);c.commit();
  }catch(SQLException ex){throw new RuntimeException(ex);}
  j.update("INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",f.release,f.word);
  j.update("INSERT INTO published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order) VALUES (?,?,?,'Fixture','',0)",f.release,f.level,f.curriculum);
  j.update("INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count) VALUES (?,1,?,1,'MANAGED',?,1,0,0)",f.release,HASH,f.actor);
  j.update("INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id) VALUES (?,?,?,'CLEARED',true,'fixture','fixture',?)",u(),f.release,HASH,f.actor);
  j.update("INSERT INTO offline_media_decisions(id,asset_id,asset_row_version,allowed,evidence_reference,actor_id) SELECT ?,id,row_version,true,'fixture',? FROM media_assets WHERE id=?",u(),f.actor,f.asset);
  j.update("INSERT INTO cf06_research.draft(id,level_id,catalog_release,catalog_digest,version,reviewed_version) VALUES (?,?,?,?,1,1)",f.draft,f.level,f.release,HASH);
  j.update("INSERT INTO cf06_research.member VALUES (?,?,1)",f.draft,f.word);
  return f;
 }
 static byte[] randomBytes(){byte[] x=new byte[32];new java.security.SecureRandom().nextBytes(x);return x;}
 static Connection connection() throws SQLException {
  Connection c=ds.getConnection();c.setAutoCommit(false);c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
  try(Statement s=c.createStatement()){s.execute("SET LOCAL lock_timeout='5s'");s.execute("SET LOCAL statement_timeout='15s'");}
  return c;
 }
 static PreparedStatement prepared(Connection c,String sql,Object... args)throws SQLException{
  PreparedStatement p=c.prepareStatement(sql);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;
 }
 static int update(Connection c,String sql,Object... args)throws SQLException{try(var p=prepared(c,sql,args)){return p.executeUpdate();}}
 static Object one(Connection c,String sql,Object... args)throws SQLException{try(var p=prepared(c,sql,args);var rs=p.executeQuery()){return rs.next()?rs.getObject(1):null;}}
 static boolean yes(Object x){return Boolean.TRUE.equals(x);}
 static void lock(Connection c,String sql,Object id)throws SQLException{if(one(c,sql,id)==null)throw new SQLException("missing lock row");}
 // Common candidate order for these operations only. Existing writers have independent lock graphs.
 static void fence(Connection c,F f)throws SQLException{
  lock(c,"SELECT id FROM identity_users WHERE id=? FOR SHARE",f.actor);
  lock(c,"SELECT id FROM identity_sessions WHERE id=? FOR SHARE",f.session);
  lock(c,"SELECT id FROM curriculums WHERE id=? FOR SHARE",f.curriculum);
  lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level);
  lock(c,"SELECT id FROM catalog_releases WHERE id=? FOR UPDATE",f.release);
  lock(c,"SELECT id FROM cf06_research.draft WHERE id=? FOR UPDATE",f.draft);
  lock(c,"SELECT id FROM media_assets WHERE id=? FOR UPDATE",f.asset);
 }
 static String eligible(Connection c,F f,long expected)throws SQLException{
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",f.actor)))return "ACTOR";
  if(!yes(one(c,"SELECT revoked_at IS NULL AND access_expires_at>clock_timestamp() AND user_id=? FROM identity_sessions WHERE id=?",f.actor,f.session)))return "SESSION";
  if(!yes(one(c,"SELECT version=? AND reviewed_version=version AND NOT closed FROM cf06_research.draft WHERE id=?",expected,f.draft)))return "STALE";
  if(!yes(one(c,"SELECT d.catalog_digest=s.content_digest AND d.level_id=r.level_id AND s.kind='MANAGED' FROM cf06_research.draft d JOIN catalog_release_seals s ON s.release_id=d.catalog_release JOIN catalog_releases r ON r.id=s.release_id WHERE d.id=?",f.draft)))return "DIGEST";
  if(!yes(one(c,"SELECT NOT EXISTS (SELECT 1 FROM cf06_research.member m WHERE m.draft_id=? AND NOT EXISTS (SELECT 1 FROM release_words rw WHERE rw.release_id=? AND rw.word_id=m.word_id AND rw.revision_no=m.revision_no))",f.draft,f.release)))return "MEMBERSHIP";
  if(!yes(one(c,"SELECT status='CLEARED' AND offline_allowed FROM release_distribution_decisions WHERE release_id=? AND content_digest=? ORDER BY decision_sequence DESC LIMIT 1",f.release,HASH)))return "RIGHTS";
  if(!yes(one(c,"SELECT a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED' AND d.allowed AND d.asset_row_version=a.row_version FROM media_assets a JOIN LATERAL (SELECT allowed,asset_row_version FROM offline_media_decisions WHERE asset_id=a.id ORDER BY decision_sequence DESC LIMIT 1) d ON true WHERE a.id=?",f.asset)))return "ASSET";
  return "OK";
 }
 static String publish(Connection c,F f,long expected,boolean fault)throws SQLException{
  fence(c,f);String e=eligible(c,f,expected);if(!e.equals("OK"))return e;
  update(c,"INSERT INTO cf06_research.publication VALUES (?,?,?,?)",f.draft,f.release,expected,HASH);
  update(c,"UPDATE cf06_research.draft SET closed=true WHERE id=?",f.draft);
  update(c,"INSERT INTO cf06_research.audit VALUES (?,?,'PUBLISH')",u(),f.draft);
  update(c,"INSERT INTO cf06_research.outbox VALUES (?,?)",u(),f.draft);
  if(fault)throw new SQLException("synthetic final fault");
  return "OK";
 }
 static String edit(Connection c,F f,long expected,UUID request,String payload)throws SQLException{
  fence(c,f);
  if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",f.actor)))return "ACTOR";
  if(!yes(one(c,"SELECT revoked_at IS NULL AND access_expires_at>clock_timestamp() AND user_id=? FROM identity_sessions WHERE id=?",f.actor,f.session)))return "SESSION";
  Object prior=one(c,"SELECT payload_digest FROM cf06_research.receipt WHERE draft_id=? AND request_id=?",f.draft,request);
  if(prior!=null)return prior.equals(payload)?"REPLAY":"CONFLICT";
  int n=update(c,"UPDATE cf06_research.draft SET version=version+1,reviewed_version=NULL WHERE id=? AND version=? AND NOT closed",f.draft,expected);
  if(n==0)return "STALE";
  update(c,"INSERT INTO cf06_research.receipt VALUES (?,?,?,?)",f.draft,request,payload,expected+1);return "OK";
 }
 static String run(F f,boolean fault)throws SQLException{try(Connection c=connection()){try{String out=publish(c,f,1,fault);c.commit();return out;}catch(SQLException e){c.rollback();throw e;}}}
 static void absent(F f){for(String table:List.of("publication","audit","outbox"))assertEquals(0,count("SELECT count(*) FROM cf06_research."+table+" WHERE draft_id=?",f.draft));}
 @Test void actualRevisionFkSealAndMembership() throws Exception {
  F f=fixture();
  assertThrows(org.springframework.dao.DataAccessException.class,()->j.update("UPDATE cf06_research.member SET revision_no=99 WHERE draft_id=?",f.draft));
  assertThrows(org.springframework.dao.DataAccessException.class,()->j.update("UPDATE release_words SET revision_no=2 WHERE release_id=?",f.release));
  assertThrows(org.springframework.dao.DataAccessException.class,()->j.update("UPDATE catalog_release_seals SET content_digest=? WHERE release_id=?",OTHER,f.release));
  assertEquals(1,count("SELECT count(*) FROM offline_release_media WHERE release_id=? AND asset_id=? AND position IS NULL",f.release,f.asset));
  String tuple=j.queryForObject("""
 SELECT jsonb_build_object('entityType',m.entity_type,'entityId',m.entity_id,'revisionNo',m.revision_no,
 'assetId',m.asset_id,'mediaType',m.media_type,'reading',m.reading,'locale',m.locale,
 'isDefault',m.is_default,'position',m.position,'altText',m.alt_text,'strokeVersion',m.stroke_version,
 'format',a.format,'sha256',a.sha256,'sizeBytes',a.size_bytes,'path','media/'||a.sha256||'.mp3')::text
 FROM offline_release_media m JOIN offline_release_asset_policy a ON a.release_id=m.release_id AND a.asset_id=m.asset_id
 WHERE m.release_id=? AND m.asset_id=?
 """,String.class,f.release,f.asset);
  Path evidence=Path.of(System.getProperty("cf06.evidence","target/cf06-evidence"));Files.createDirectories(evidence);Files.writeString(evidence.resolve("catalog-audio-row.json"),tuple);
  j.update("UPDATE cf06_research.member SET revision_no=2 WHERE draft_id=?",f.draft); // valid FK, wrong release membership
  assertEquals("MEMBERSHIP",run(f,false));absent(f);
  j.update("UPDATE cf06_research.member SET revision_no=1 WHERE draft_id=?",f.draft);
  j.update("UPDATE cf06_research.draft SET catalog_digest=? WHERE id=?",OTHER,f.draft);
  assertEquals("DIGEST",run(f,false));absent(f);
 }
 // Wait for actual lock wait (not a sleep-only ordering assumption).
 static String race(F f,java.util.function.Consumer<Connection> first,boolean firstCommits,boolean secondEdit)throws Exception{
  ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<Integer> pid=new CompletableFuture<>();
  try(Connection holder=connection()){
   int blocker=((Number)one(holder,"SELECT pg_backend_pid()")).intValue();
   first.accept(holder);
   Future<String> result=pool.submit(()->{try(Connection c=connection()){pid.complete(((Number)one(c,"SELECT pg_backend_pid()")).intValue());String out=secondEdit?edit(c,f,1,u(),HASH):publish(c,f,1,false);c.commit();return out;}});
   int waiting=pid.get(3,TimeUnit.SECONDS);long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);boolean seen=false;
   while(System.nanoTime()<limit){if(j.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting)){seen=true;break;}Thread.sleep(20);}
   assertTrue(seen,"expected real blocking relationship");
   if(firstCommits)holder.commit();else holder.rollback();
   return result.get(10,TimeUnit.SECONDS);
  }finally{pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);}
 }
 interface SqlAction{void run(Connection c)throws SQLException;}
 static java.util.function.Consumer<Connection> sql(SqlAction a){return c->{try{a.run(c);}catch(SQLException e){throw new RuntimeException(e);}};}
 @Test void editWinsInvalidatesReview() throws Exception {F f=fixture();assertEquals("STALE",race(f,sql(c->assertEquals("OK",edit(c,f,1,u(),HASH))),true,false));absent(f);}
 @Test void publicationWinsAgainstEdit() throws Exception {F f=fixture();assertEquals("STALE",race(f,sql(c->assertEquals("OK",publish(c,f,1,false))),true,true));assertEquals(1,count("SELECT count(*) FROM cf06_research.publication WHERE draft_id=?",f.draft));}
 @Test void concurrentPublicationSingleWinner() throws Exception {F f=fixture();assertEquals("STALE",race(f,sql(c->assertEquals("OK",publish(c,f,1,false))),true,false));assertEquals(1,count("SELECT count(*) FROM cf06_research.audit WHERE draft_id=?",f.draft));}
 @Test void textRightsRevocationWins() throws Exception {F f=fixture();assertEquals("RIGHTS",race(f,sql(c->{lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level);update(c,"INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id) VALUES (?,?,?,'RESTRICTED',false,'fixture','fixture',?)",u(),f.release,HASH,f.actor);}),true,false));absent(f);}
 @Test void mediaRightsRevocationWins() throws Exception {F f=fixture();assertEquals("ASSET",race(f,sql(c->update(c,"UPDATE media_assets SET rights_status='RESTRICTED',rights_by=?,rights_at=clock_timestamp(),rights_reason='fixture revoke' WHERE id=?",f.actor,f.asset)),true,false));absent(f);}
 @Test void sessionRevocationWins() throws Exception {F f=fixture();assertEquals("SESSION",race(f,sql(c->update(c,"UPDATE identity_sessions SET revoked_at=clock_timestamp() WHERE id=?",f.session)),true,false));absent(f);}
 @Test void actorDemotionWins() throws Exception {F f=fixture();assertEquals("ACTOR",race(f,sql(c->update(c,"UPDATE identity_users SET role='USER' WHERE id=?",f.actor)),true,false));absent(f);}
 @Test void rollbackAndRetryAtomic() throws Exception {
  F f=fixture();assertThrows(SQLException.class,()->run(f,true));absent(f);assertEquals(0,count("SELECT count(*) FROM cf06_research.draft WHERE id=? AND closed",f.draft));assertEquals("OK",run(f,false));
  for(String table:List.of("publication","audit","outbox"))assertEquals(1,count("SELECT count(*) FROM cf06_research."+table+" WHERE draft_id=?",f.draft));
 }
 @Test void requestIdentityAndRollback() throws Exception {
  F f=fixture();UUID req=u();
  try(Connection c=connection()){assertEquals("OK",edit(c,f,1,req,HASH));c.rollback();}
  assertEquals(0,count("SELECT count(*) FROM cf06_research.receipt WHERE draft_id=?",f.draft));
  try(Connection c=connection()){assertEquals("OK",edit(c,f,1,req,HASH));c.commit();}
  try(Connection c=connection()){assertEquals("REPLAY",edit(c,f,1,req,HASH));assertEquals("CONFLICT",edit(c,f,1,req,OTHER));c.commit();}
  assertEquals(1,count("SELECT count(*) FROM cf06_research.receipt WHERE draft_id=?",f.draft));assertEquals(2L,j.queryForObject("SELECT version FROM cf06_research.draft WHERE id=?",Long.class,f.draft));
  j.update("UPDATE identity_users SET role='USER' WHERE id=?",f.actor);
  try(Connection c=connection()){assertEquals("ACTOR",edit(c,f,1,req,HASH));c.rollback();}
 }
 @Test void readCommittedVersusRepeatableRead() throws Exception {
  F f=fixture();
  try(Connection rr=connection();Connection writer=connection()){
   rr.rollback();rr.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
   assertEquals(1L,one(rr,"SELECT version FROM cf06_research.draft WHERE id=?",f.draft));
   assertEquals("OK",edit(writer,f,1,u(),HASH));writer.commit();
   assertEquals(1L,one(rr,"SELECT version FROM cf06_research.draft WHERE id=?",f.draft));
   rr.rollback();
  }
  assertEquals(2L,j.queryForObject("SELECT version FROM cf06_research.draft WHERE id=?",Long.class,f.draft));
 }
 @Test void lockTimeoutIsNotSuccess() throws Exception {
  F f=fixture();try(Connection holder=connection();Connection waiter=connection()){
   lock(holder,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level);
   try(Statement s=waiter.createStatement()){s.execute("SET LOCAL lock_timeout='150ms'");}
   SQLException e=assertThrows(SQLException.class,()->lock(waiter,"SELECT id FROM levels WHERE id=? FOR UPDATE",f.level));assertEquals("55P03",e.getSQLState());waiter.rollback();holder.rollback();
  }absent(f);assertEquals("OK",run(f,false));
 }
 @Test void independentLevelProgress() throws Exception {
  F a=fixture(),b=fixture();ExecutorService pool=Executors.newSingleThreadExecutor();
  try(Connection holder=connection()){
   fence(holder,a);Future<String> future=pool.submit(()->run(b,false));assertEquals("OK",future.get(5,TimeUnit.SECONDS));holder.rollback();
  }finally{pool.shutdownNow();}
 }

 @Test void backendTerminationRollsBackBeforeCommit() throws Exception {
  F f=fixture();
  try(Connection c=connection()){
   int pid=((Number)one(c,"SELECT pg_backend_pid()")).intValue();
   assertEquals("OK",publish(c,f,1,false));
   assertTrue(j.queryForObject("SELECT pg_terminate_backend(?)",Boolean.class,pid));
   assertThrows(SQLException.class,c::commit);
  }
  absent(f);assertEquals(0,count("SELECT count(*) FROM cf06_research.draft WHERE id=? AND closed",f.draft));
  assertEquals("OK",run(f,false));
 }
 @Test void inverseLockOrderDeadlockIsDetected() throws Exception {
  F a=fixture(),b=fixture();ExecutorService pool=Executors.newSingleThreadExecutor();CountDownLatch secondLocked=new CountDownLatch(1);
  try(Connection first=connection()){
   try(Statement s=first.createStatement()){s.execute("SET LOCAL deadlock_timeout='100ms'");}
   lock(first,"SELECT id FROM levels WHERE id=? FOR UPDATE",a.level);
   Future<String> other=pool.submit(()->{try(Connection c=connection()){
    try(Statement s=c.createStatement()){s.execute("SET LOCAL deadlock_timeout='100ms'");}
    lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",b.level);secondLocked.countDown();
    try{lock(c,"SELECT id FROM levels WHERE id=? FOR UPDATE",a.level);c.rollback();return "OK";}catch(SQLException e){c.rollback();return e.getSQLState();}
   }});
   assertTrue(secondLocked.await(3,TimeUnit.SECONDS));
   String outcome;
   try{lock(first,"SELECT id FROM levels WHERE id=? FOR UPDATE",b.level);first.rollback();outcome="OK";}catch(SQLException e){first.rollback();outcome=e.getSQLState();}
   assertEquals(Set.of("OK","40P01"),Set.of(outcome,other.get(10,TimeUnit.SECONDS)));
  }finally{pool.shutdownNow();}
 }
 @Test void sortedAssetLocksAvoidInverseInputDeadlock() throws Exception {
  F a=fixture(),b=fixture();ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<Integer> pid=new CompletableFuture<>();
  try(Connection first=connection()){
   int blocker=((Number)one(first,"SELECT pg_backend_pid()")).intValue();
   lockAssets(first,a.asset,b.asset);
   Future<Boolean> other=pool.submit(()->{try(Connection c=connection()){pid.complete(((Number)one(c,"SELECT pg_backend_pid()")).intValue());lockAssets(c,b.asset,a.asset);c.commit();return true;}});
   int waiting=pid.get(3,TimeUnit.SECONDS);long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);boolean seen=false;
   while(System.nanoTime()<limit){if(j.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting)){seen=true;break;}Thread.sleep(20);}
   assertTrue(seen);first.commit();assertTrue(other.get(10,TimeUnit.SECONDS));
  }finally{pool.shutdownNow();}
 }
 static void lockAssets(Connection c,UUID a,UUID b)throws SQLException{
  try(var p=prepared(c,"SELECT id FROM media_assets WHERE id IN (?,?) ORDER BY id FOR UPDATE",a,b);var rs=p.executeQuery()){int n=0;while(rs.next())n++;assertEquals(2,n);}
 }
 static String issueCandidate(F f,UUID challenge)throws SQLException{
  try(Connection c=connection()){
   fence(c,f);
   if(!yes(one(c,"SELECT status='ACTIVE' AND role='ADMIN' FROM identity_users WHERE id=?",f.actor)))return "ACTOR";
   if(!yes(one(c,"SELECT revoked_at IS NULL AND access_expires_at>clock_timestamp() AND user_id=? FROM identity_sessions WHERE id=?",f.actor,f.session)))return "SESSION";
   if(!yes(one(c,"SELECT status='CLEARED' AND offline_allowed FROM release_distribution_decisions WHERE release_id=? AND content_digest=? ORDER BY decision_sequence DESC LIMIT 1",f.release,HASH)))return "RIGHTS";
   if(!yes(one(c,"SELECT a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED' AND d.allowed AND d.asset_row_version=a.row_version FROM media_assets a JOIN LATERAL (SELECT allowed,asset_row_version FROM offline_media_decisions WHERE asset_id=a.id ORDER BY decision_sequence DESC LIMIT 1) d ON true WHERE a.id=?",f.asset)))return "ASSET";
   int n=update(c,"UPDATE cf06_research.challenge SET consumed=true WHERE id=? AND draft_id=? AND actor=? AND session_id=? AND NOT consumed",challenge,f.draft,f.actor,f.session);
   if(n==0)return "REPLAY";
   update(c,"INSERT INTO cf06_research.grant_record VALUES (?,?,?)",challenge,f.draft,f.actor);c.commit();return "OK";
  }
 }
 static UUID challenge(F f){UUID id=u();j.update("INSERT INTO cf06_research.challenge(id,draft_id,actor,session_id) VALUES (?,?,?,?)",id,f.draft,f.actor,f.session);return id;}
 @Test void grantChallengeConcurrentSingleWinnerAndRevocation() throws Exception {
  F f=fixture();assertEquals("OK",run(f,false));UUID nonce=challenge(f);ExecutorService pool=Executors.newFixedThreadPool(2);CyclicBarrier barrier=new CyclicBarrier(2);
  try{
   Callable<String> task=()->{barrier.await(3,TimeUnit.SECONDS);return issueCandidate(f,nonce);};
   Future<String> a=pool.submit(task),b=pool.submit(task);
   assertEquals(Set.of("OK","REPLAY"),Set.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS)));
  }finally{pool.shutdownNow();}
  assertEquals(1,count("SELECT count(*) FROM cf06_research.grant_record WHERE draft_id=?",f.draft));
  UUID later=challenge(f);j.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=?",f.session);
  assertEquals("SESSION",issueCandidate(f,later));assertEquals(0,count("SELECT count(*) FROM cf06_research.challenge WHERE id=? AND consumed",later));
 }
}
