package com.example.steambeta.backend;

import com.example.steambeta.backend.context.*;
import com.example.steambeta.backend.persistence.*;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

/** PostgreSQL only. Never uses the application database or silently skips integration. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PersistenceIT {
    private PostgreSQLContainer container;
    private String url, adminUser, adminPassword;
    private final String password = UUID.randomUUID().toString();
    private ConfigurableApplicationContext app;
    private volatile CyclicBarrier transactionBarrier;
    private static final ThreadLocal<ActorProvider.Actor> ACTOR = new ThreadLocal<>();
    private final UUID upgradedAccount = UUID.randomUUID();
    private final UUID upgradedUniversity = UUID.randomUUID();
    private final UUID upgradedStudent = UUID.randomUUID();

    @Configuration(proxyBeanMethods = false)
    static class FixtureAuthentication {
        @Bean @org.springframework.context.annotation.Primary ActorProvider fixtureActor() {
            return () -> {
                if(ACTOR.get()!=null) return ACTOR.get();
                return new com.example.steambeta.backend.auth.SecurityActorProvider().requireValidatedActor();
            };
        }
    }

    @BeforeAll void migrateAndBootWithLimitedLogin() throws Exception {
        url = System.getenv("REPLICA_TEST_ADMIN_URL");
        if (url == null) {
            container = new PostgreSQLContainer("postgres:18.6")
                    .withDatabaseName("replica_test_persistence")
                    .withUsername("fixture_admin").withPassword(password);
            container.start();
            url = container.getJdbcUrl(); adminUser = container.getUsername();
            adminPassword = container.getPassword();
        } else {
            adminUser = Objects.requireNonNull(System.getenv("REPLICA_TEST_ADMIN_USER"));
            adminPassword = Objects.requireNonNull(System.getenv("REPLICA_TEST_ADMIN_PASSWORD"));
        }
        try (var c = admin(); var s = c.createStatement()) {
            try (var r = s.executeQuery("select current_database(), to_regnamespace('replica'), to_regnamespace('replica_meta')")) {
                assertTrue(r.next());
                assertTrue(r.getString(1).startsWith("replica_test_"), "Disposable DB name must start replica_test_");
                assertNull(r.getString(2), "Use a fresh disposable database; no cleanup/baseline is performed");
                assertNull(r.getString(3));
            }
            s.execute("create role replica_app nologin nosuperuser nobypassrls");
            s.execute("create role replica_academic nologin nosuperuser nobypassrls");
            s.execute("create role fixture_runtime login nosuperuser nobypassrls password '"+password+"' in role replica_app");
            s.execute("create role fixture_academic login nosuperuser nobypassrls password '"+password+"' in role replica_academic");
            s.execute("create role fixture_migrator login nosuperuser nobypassrls password '"+password+"'");
            s.execute("grant create on database " + c.getCatalog() + " to fixture_migrator");
        }
        // Exercise V3 with a populated V2 database, not only a fresh schema.
        org.flywaydb.core.Flyway.configure()
                .dataSource(url, "fixture_migrator", password)
                .defaultSchema("replica_meta").schemas("replica_meta")
                .placeholders(Map.of("backendLogin", "fixture_runtime"))
                .target("2").load().migrate();
        try (var c = admin()) {
            c.setAutoCommit(false);
            execute(c, "insert into replica.university(id,code,name) values (?,?,'Existing university')",
                    upgradedUniversity, upgradedUniversity.toString());
            execute(c, "insert into replica.student(id,university_id,alias) values (?,?,'Existing alias')",
                    upgradedStudent, upgradedUniversity);
            execute(c, """
                    insert into replica.access_account(id,login_identifier,password_hash,university_id,student_id)
                    values (?,?,'fixture-unused-hash',?,?)
                    """, upgradedAccount, "upgrade." + upgradedAccount, upgradedUniversity, upgradedStudent);
            c.commit();
        }
        // Reproduce the actual applied V5 history before upgrading, without repair.
        org.flywaydb.core.Flyway.configure()
                .dataSource(url, "fixture_migrator", password)
                .defaultSchema("replica_meta").schemas("replica_meta")
                .placeholders(Map.of("backendLogin", "fixture_runtime"))
                .target("5").load().migrate();
        assertEquals(-689475352, ((Number) scalarChecksumV5()).intValue());
        try (var migrationApp = new SpringApplicationBuilder(BackendApplication.class)
                .run("--spring.profiles.active=migration",
                     "--REPLICA_DB_URL="+url,
                     "--REPLICA_DB_USER=fixture_runtime",
                     "--REPLICA_DB_PASSWORD="+password,
                     "--REPLICA_MIGRATION_USER=fixture_migrator",
                     "--REPLICA_MIGRATION_PASSWORD="+password)) {
            assertTrue(migrationApp.isActive());
        }
        app = new SpringApplicationBuilder(BackendApplication.class, FixtureAuthentication.class)
                .run("--spring.datasource.url="+url,
                     "--server.port=0", "--server.servlet.session.cookie.secure=false",
                     "--spring.datasource.username=fixture_runtime",
                     "--spring.datasource.password="+password,
                     "--spring.datasource.hikari.maximum-pool-size=1",
                     "--spring.flyway.enabled=false");
    }

    @AfterAll void close() {
        if (app != null) app.close();
        if (container != null) container.stop();
        ACTOR.remove();
    }
    private Connection admin() throws SQLException { return DriverManager.getConnection(url,adminUser,adminPassword); }
    private Object scalarChecksumV5() throws SQLException {
        try(var c=admin()) { return scalar(c,"select checksum from replica_meta.flyway_schema_history where version='5'"); }
    }
    private Connection login(String user) throws SQLException { return DriverManager.getConnection(url,user,password); }
    private <T> T as(UUID university, UUID student, Supplier<T> action) {
        ACTOR.set(new ActorProvider.Actor(university, student));
        try { return app.getBean(ActorTransactions.class).execute(action); }
        finally { ACTOR.remove(); }
    }
    private <T> T bean(Class<T> type) { return app.getBean(type); }
    private static void execute(Connection c, String sql, Object... values) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            for(int i=0;i<values.length;i++) s.setObject(i+1,values[i]);
            s.execute();
        }
    }
    private static Object scalar(Connection c, String sql, Object... values) throws SQLException {
        try(var s=c.prepareStatement(sql)) {
            for(int i=0;i<values.length;i++) s.setObject(i+1,values[i]);
            try(var r=s.executeQuery()) { assertTrue(r.next()); return r.getObject(1); }
        }
    }
    private long count(String sql, Object... values) throws SQLException {
        try(var c=admin()) { return ((Number)scalar(c,sql,values)).longValue(); }
    }
    private static void context(Connection c, UUID university, UUID student) throws SQLException {
        execute(c,"select set_config('replica.university_id', ?, true), set_config('replica.student_id', ?, true)",
                university.toString(),student.toString());
    }
    private record Fixture(UUID university, UUID student, UUID peer, UUID subject, UUID offering,
                           UUID secondOffering, UUID emptyOffering, UUID activity, UUID merit, UUID permanent,
                           UUID item) {}
    private Fixture fixture() throws SQLException {
        var f=new Fixture(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
                UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
                UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());
        try(var c=admin()) {
            c.setAutoCommit(false);
            execute(c,"insert into replica.university(id,code,name) values (?,?,'University')",f.university,f.university.toString());
            for(var student:List.of(f.student,f.peer)) {
                execute(c,"insert into replica.student(id,university_id,alias) values (?,?,'Student')",student,f.university);
                execute(c,"insert into replica.wallet(university_id,student_id,balance) values (?,?,100)",f.university,student);
            }
            execute(c,"insert into replica.subject(id,university_id,code,name) values (?,?,'SUB','Subject')",f.subject,f.university);
            for(var offering:List.of(f.offering,f.secondOffering,f.emptyOffering)) {
                execute(c,"insert into replica.offering(id,university_id,subject_id,term_code,section_code) values (?,?,?,'2026',?)",
                        offering,f.university,f.subject,offering.toString());
            }
            execute(c,"insert into replica.activity(id,university_id,offering_id,code,name) values (?,?,?,'A','Activity')",f.activity,f.university,f.offering);
            context(c,f.university,f.student);
            for(var offering:List.of(f.offering,f.secondOffering,f.emptyOffering)) {
                scalar(c,"select replica.open_enrollment(?)",offering);
                for(var student:List.of(f.student,f.peer))
                    execute(c,"insert into replica.enrollment(university_id,student_id,offering_id) values (?,?,?)",f.university,student,offering);
            }
            execute(c,"insert into replica.activity_completion(university_id,student_id,offering_id,activity_id) values (?,?,?,?)",f.university,f.student,f.offering,f.activity);
            execute(c,"insert into replica.merit_definition(id,university_id,code,kind,scope,title) values (?,?,'M','ACHIEVEMENT','OFFERING','Edition merit')",f.merit,f.university);
            execute(c,"insert into replica.merit_definition(id,university_id,code,kind,scope,title) values (?,?,'P','BADGE','PERMANENT','Permanent merit')",f.permanent,f.university);
            execute(c,"insert into replica.store_item(id,university_id,sku,name,points_price,stock) values (?,?,'SKU','Shirt',10,1)",f.item,f.university);
            c.commit();
        }
        return f;
    }

    @Test void migrationAndAllReadMappingsRespectRlsAndCommunityBoundary() throws Exception {
        var f=fixture(); var other=fixture();
        award(f,f.offering,"activity-completed:"+f.activity,5,f.merit);
        redeem(f,f.student,UUID.randomUUID());
        assertEquals(1,count("select count(*) from replica_meta.flyway_schema_history where success and version='1'"));
        as(f.university,f.student,()->{
            assertEquals(1,bean(UniversityRepository.class).read(f.university).size());
            assertEquals(1,bean(StudentRepository.class).read(f.university,f.student).size());
            assertTrue(bean(StudentRepository.class).read(f.university,f.peer).isEmpty());
            assertEquals(1,bean(SubjectRepository.class).read(f.university).size());
            assertEquals(3,bean(OfferingRepository.class).read(f.university).size());
            assertEquals(3,bean(EnrollmentRepository.class).read(f.university,f.student).size());
            assertTrue(bean(EnrollmentRepository.class).read(f.university,f.peer).isEmpty());
            assertTrue(bean(EnrollmentRepository.class).read(other.university,other.student).isEmpty());
            assertEquals(1,bean(ActivityRepository.class).read(f.university,f.offering).size());
            assertEquals(1,bean(ActivityCompletionRepository.class).read(f.university,f.student).size());
            assertTrue(bean(ActivityCompletionRepository.class).read(f.university,f.peer).isEmpty());
            assertEquals(2,bean(MeritDefinitionRepository.class).read(f.university).size());
            assertEquals(MeritScope.OFFERING,bean(StudentMeritRepository.class).read(f.university,f.student).getFirst().getScope());
            assertTrue(bean(StudentMeritRepository.class).read(f.university,f.peer).isEmpty());
            assertEquals(5,bean(PointCreditRepository.class).read(f.university,f.student).getFirst().getPoints());
            assertEquals(95,bean(WalletRepository.class).read(f.university,f.student).getFirst().getBalance());
            assertTrue(bean(WalletRepository.class).read(other.university,other.student).isEmpty());
            assertTrue(bean(WalletRepository.class).read(f.university,f.peer).isEmpty());
            assertEquals(1,bean(StoreItemRepository.class).read(f.university).size());
            assertTrue(bean(StoreItemRepository.class).read(other.university).isEmpty());
            assertEquals(RedemptionStatus.PENDING_PICKUP,bean(RedemptionRepository.class).read(f.university,f.student).getFirst().getStatus());
            assertTrue(bean(RedemptionRepository.class).read(f.university,f.peer).isEmpty());
            var progress=bean(ViewRepository.class).progress(f.university,f.student);
            assertEquals(new BigDecimal("100.00"),progress.stream().filter(p->p.getOfferingId().equals(f.offering)).findFirst().orElseThrow().getProgressPercent());
            assertNull(progress.stream().filter(p->p.getOfferingId().equals(f.emptyOffering)).findFirst().orElseThrow().getProgressPercent());
            assertTrue(bean(ViewRepository.class).progress(f.university,f.peer).isEmpty());
            assertTrue(bean(ViewRepository.class).profile(other.student).isPresent());
            assertEquals(1,bean(ViewRepository.class).merits(f.student).size());
            return null;
        });
        as(f.university,f.peer,()->{
            assertTrue(bean(RedemptionRepository.class).read(f.university,f.student).isEmpty());
            assertTrue(bean(PointCreditRepository.class).read(f.university,f.student).isEmpty());
            return null;
        });
    }

    @Test void pooledConnectionLosesContextAfterCommitAndRollback() throws Exception {
        var f=fixture();
        int pid=as(f.university,f.student,()-> ((Number)bean(jakarta.persistence.EntityManager.class)
                .createNativeQuery("select pg_backend_pid()").getSingleResult()).intValue());
        assertThrows(IllegalArgumentException.class,()->as(f.university,f.student,()->{throw new IllegalArgumentException("fixture rollback");}));
        try(var c=bean(DataSource.class).getConnection()) {
            assertEquals(pid,((Number)scalar(c,"select pg_backend_pid()")).intValue());
            assertNull(scalar(c,"select nullif(current_setting('replica.university_id',true),'')"));
            assertNull(scalar(c,"select nullif(current_setting('replica.student_id',true),'')"));
            assertEquals(0,((Number)scalar(c,"select count(*) from replica.wallet")).intValue());
        }
    }

    private UUID redeem(Fixture f, UUID student, UUID key) throws SQLException {
        try(var c=login("fixture_runtime")) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED); c.setAutoCommit(false);
            context(c,f.university,student);
            awaitTransactionPeer();
            var id=(UUID)scalar(c,"select id from replica.redeem_item(?,?,?)",f.item,key,10L);
            c.commit(); return id;
        }
    }
    private UUID award(Fixture f, UUID offering, String source, long points, UUID merit) throws SQLException {
        try(var c=login("fixture_academic")) {
            c.setAutoCommit(false); context(c,f.university,f.student);
            awaitTransactionPeer();
            var id=(UUID)scalar(c,"select id from replica.award_merit(?,?,?,?,?)",f.student,merit,offering,source,points);
            c.commit(); return id;
        }
    }
    private <T> List<T> simultaneous(Callable<T> first, Callable<T> second) throws Exception {
        transactionBarrier = new CyclicBarrier(2);
        var ready=new CountDownLatch(2); var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit(()->{ready.countDown(); assertTrue(start.await(10,TimeUnit.SECONDS));return first.call();});
            var b=executor.submit(()->{ready.countDown(); assertTrue(start.await(10,TimeUnit.SECONDS));return second.call();});
            assertTrue(ready.await(10,TimeUnit.SECONDS)); start.countDown();
            return List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
        } finally { transactionBarrier = null; }
    }
    private void awaitTransactionPeer() {
        var barrier = transactionBarrier;
        if (barrier != null) {
            try { barrier.await(10, TimeUnit.SECONDS); }
            catch (Exception e) { throw new IllegalStateException("Concurrent transaction did not arrive", e); }
        }
    }
    private String redeemOutcome(Fixture f,UUID student) throws SQLException {
        try { redeem(f,student,UUID.randomUUID()); return "OK"; }
        catch(SQLException e) { return e.getSQLState(); }
    }
    @Test void lastUnitCreatesOneCouponAndOneCharge() throws Exception {
        var f=fixture();
        var outcomes=simultaneous(()->redeemOutcome(f,f.student),()->redeemOutcome(f,f.peer));
        assertEquals(Set.of("OK","P1006"),new HashSet<>(outcomes));
        assertEquals(1,count("select count(*) from replica.redemption where item_id=?",f.item));
        assertEquals(0,count("select stock from replica.store_item where id=?",f.item));
        assertEquals(190,count("select sum(balance) from replica.wallet where university_id=?",f.university));
    }
    @Test void sameRedemptionKeyChargesOnlyOnceAndRejectsChangedParameters() throws Exception {
        var f=fixture(); var key=UUID.randomUUID();
        var ids=simultaneous(()->redeem(f,f.student,key),()->redeem(f,f.student,key));
        assertEquals(ids.getFirst(),ids.getLast());
        assertEquals(1,count("select count(*) from replica.redemption where item_id=?",f.item));
        assertEquals(90,count("select balance from replica.wallet where student_id=?",f.student));
        assertEquals(0,count("select stock from replica.store_item where id=?",f.item));
        try(var c=login("fixture_runtime")) {
            c.setAutoCommit(false);context(c,f.university,f.student);
            assertEquals("P1003",assertThrows(SQLException.class,()->scalar(c,"select id from replica.redeem_item(?,?,?)",f.item,key,11L)).getSQLState());
            c.rollback();
        }
    }
    @Test void sameAcademicOriginCreditsOnce() throws Exception {
        var f=fixture(); var source="activity-completed:"+f.activity;
        var ids=simultaneous(()->award(f,f.offering,source,25,f.merit),()->award(f,f.offering,source,25,f.merit));
        assertEquals(ids.getFirst(),ids.getLast());
        assertEquals(1,count("select count(*) from replica.student_merit where student_id=?",f.student));
        assertEquals(1,count("select count(*) from replica.point_credit where student_id=?",f.student));
        assertEquals(25,count("select sum(points) from replica.point_credit where student_id=?",f.student));
        assertEquals(125,count("select balance from replica.wallet where student_id=?",f.student));
        assertEquals("P1103",assertThrows(SQLException.class,()->award(f,f.offering,source,26,f.merit)).getSQLState());
    }
    @Test void offeringMeritRepeatsAcrossEditionsAndZeroPointsCreatesNoCredit() throws Exception {
        var f=fixture();
        award(f,f.offering,"event:"+UUID.randomUUID(),10,f.merit);
        award(f,f.secondOffering,"event:"+UUID.randomUUID(),0,f.merit);
        award(f,f.offering,"event:"+UUID.randomUUID(),0,f.permanent);
        assertEquals("P1104",assertThrows(SQLException.class,()->award(f,f.secondOffering,"event:"+UUID.randomUUID(),0,f.permanent)).getSQLState());
        assertEquals(2,count("select count(*) from replica.student_merit where student_id=? and merit_id=?",f.student,f.merit));
        assertEquals(3,count("select count(*) from replica.student_merit where student_id=?",f.student));
        assertEquals(1,count("select count(*) from replica.point_credit where student_id=?",f.student));
        assertEquals(110,count("select balance from replica.wallet where student_id=?",f.student));
    }
    @Test void openedEnrollmentFreezesRequiredPlanButAllowsOptionalMaintenance() throws Exception {
        var f=fixture();
        try(var c=login("fixture_academic")) {
            c.setAutoCommit(false); context(c,f.university,f.student);
            var first=scalar(c,"select replica.open_enrollment(?)",f.offering);
            assertEquals(first,scalar(c,"select replica.open_enrollment(?)",f.offering));c.commit();
        }
        try(var c=admin()) {
            assertEquals("P1203",assertThrows(SQLException.class,()->execute(c,"update replica.activity set name='Changed' where id=?",f.activity)).getSQLState());
            assertEquals("P1203",assertThrows(SQLException.class,()->execute(c,"delete from replica.activity where id=?",f.activity)).getSQLState());
            assertEquals("P1203",assertThrows(SQLException.class,()->execute(c,"insert into replica.activity(university_id,offering_id,code,name) values (?,?,'NEW','New')",f.university,f.offering)).getSQLState());
            var optional=UUID.randomUUID();
            execute(c,"insert into replica.activity(id,university_id,offering_id,code,name,required) values (?,?,?,'OPT','Optional',false)",optional,f.university,f.offering);
            execute(c,"update replica.activity set name='Updated' where id=?",optional);
            assertEquals("P1203",assertThrows(SQLException.class,()->execute(c,"update replica.activity set required=true where id=?",optional)).getSQLState());
            execute(c,"delete from replica.activity where id=?",optional);
            assertEquals("P1201",assertThrows(SQLException.class,()->execute(c,"update replica.offering set enrollment_opened_at=null where id=?",f.offering)).getSQLState());
        }
        assertEquals(1,count("select count(*) from replica.activity where offering_id=?",f.offering));
    }
    private java.net.URI endpoint(String path) {
        return java.net.URI.create("http://127.0.0.1:"+app.getEnvironment().getProperty("local.server.port")+path);
    }
    private final class Browser {
        final java.net.CookieManager cookies=new java.net.CookieManager(null,java.net.CookiePolicy.ACCEPT_ALL);
        final java.net.http.HttpClient http=java.net.http.HttpClient.newBuilder().cookieHandler(cookies).build();
        String csrfHeader,csrfToken;
        java.net.http.HttpResponse<String> get(String path) throws Exception {
            return http.send(java.net.http.HttpRequest.newBuilder(endpoint(path)).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        }
        java.net.http.HttpResponse<String> post(String path,String body,boolean csrf) throws Exception {
            var builder=java.net.http.HttpRequest.newBuilder(endpoint(path)).header("Content-Type","application/x-www-form-urlencoded")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body));
            if(csrf)builder.header(csrfHeader,csrfToken);
            return http.send(builder.build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        }
        java.net.http.HttpResponse<String> register(String body, boolean includeCsrf) throws Exception {
            return jsonPost("/api/auth/register", body, includeCsrf);
        }
        java.net.http.HttpResponse<String> jsonPost(String path, String body, boolean includeCsrf) throws Exception {
            var request = java.net.http.HttpRequest.newBuilder(endpoint(path))
                    .header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body));
            if (includeCsrf) request.header(csrfHeader, csrfToken);
            return http.send(request.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        }
        java.net.http.HttpResponse<String> jsonMethod(String method,String path,String body,boolean includeCsrf) throws Exception {
            var request=java.net.http.HttpRequest.newBuilder(endpoint(path)).header("Content-Type","application/json")
                    .method(method,body==null?java.net.http.HttpRequest.BodyPublishers.noBody():java.net.http.HttpRequest.BodyPublishers.ofString(body));
            if(includeCsrf)request.header(csrfHeader,csrfToken);
            return http.send(request.build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        }
        void csrf() throws Exception {
            var response=get("/api/auth/csrf");assertEquals(200,response.statusCode());
            var node=bean(tools.jackson.databind.ObjectMapper.class).readTree(response.body());
            csrfHeader=node.get("headerName").asText();csrfToken=node.get("token").asText();
        }
        java.net.http.HttpResponse<String> login(String name,String secret) throws Exception {
            return post("/api/auth/login","login="+java.net.URLEncoder.encode(name,java.nio.charset.StandardCharsets.UTF_8)
                    +"&password="+java.net.URLEncoder.encode(secret,java.nio.charset.StandardCharsets.UTF_8),true);
        }
        String sessionId() { return cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue(); }
    }
    private void accessAccount(Fixture f,String login,String secret,boolean enabled) throws Exception {
        try(var c=admin()) {
            execute(c,"insert into replica.access_account(login_identifier,password_hash,enabled,university_id,student_id) values (?,?,?,?,?)",
                    login,bean(org.springframework.security.crypto.password.PasswordEncoder.class).encode(secret),enabled,f.university,f.student);
        }
    }
    @Test void httpLoginCsrfFixationLogoutAndGenericFailures() throws Exception {
        var f=fixture();String login="fixture."+UUID.randomUUID(),secret=UUID.randomUUID().toString();
        accessAccount(f,login,secret,true);var browser=new Browser();
        var denied=browser.get("/api/me");assertEquals(401,denied.statusCode());assertTrue(denied.body().contains("session_required"));
        assertEquals(401,browser.get("/api/me/library").statusCode());
        assertEquals(403,browser.post("/api/auth/login","login=x&password=x",false).statusCode());
        browser.csrf();String anonymousSession=browser.sessionId();
        var cookie=browser.cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("JSESSIONID")).findFirst().orElseThrow();
        assertTrue(cookie.isHttpOnly());
        assertEquals(401,browser.login(login,"wrong").statusCode());
        String invalid=browser.login("missing.fixture","wrong").body();
        assertEquals(invalid,browser.login(login,"wrong").body());
        var accepted=browser.login("  "+login.toUpperCase(Locale.ROOT)+"  ",secret);
        assertEquals(200,accepted.statusCode());assertNotEquals(anonymousSession,browser.sessionId());
        assertTrue(accepted.headers().allValues("Set-Cookie").stream().anyMatch(v->v.contains("SameSite=Strict") && v.contains("HttpOnly")));
        assertFalse(accepted.body().contains(secret));assertFalse(accepted.body().contains("password"));
        var identity=bean(tools.jackson.databind.ObjectMapper.class).readTree(accepted.body());
        assertEquals(3,identity.size());assertEquals(f.student.toString(),identity.get("studentId").asText());
        assertEquals(403,browser.post("/api/auth/logout","",false).statusCode());
        assertEquals(403,browser.post("/api/auth/logout","",true).statusCode(),"Pre-login CSRF token must be retired");
        assertEquals(200,browser.get("/api/me").statusCode());
        browser.csrf();String oldSession=browser.sessionId();
        assertEquals(204,browser.post("/api/auth/logout","",true).statusCode());
        assertEquals(401,browser.get("/api/me").statusCode());
        var replay=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(endpoint("/api/me"))
                .header("Cookie","JSESSIONID="+oldSession).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(401,replay.statusCode());
        var disabled=fixture();accessAccount(disabled,"disabled."+disabled.student,secret,false);
        browser.csrf();assertEquals(invalid,browser.login("disabled."+disabled.student,secret).body());
    }
    @Test void httpDemoLibraryIsolatedAcrossStudentsUniversitiesAndReusablePool() throws Exception {
        var passwords=Map.of("alba",UUID.randomUUID().toString(),"bruno",UUID.randomUUID().toString(),"celia",UUID.randomUUID().toString());
        try(var c=admin()) {
            c.setAutoCommit(false);
            var dataset=new com.example.steambeta.backend.demo.DemoDataset(c);
            dataset.load(bean(org.springframework.security.crypto.password.PasswordEncoder.class),passwords);
            dataset.load(bean(org.springframework.security.crypto.password.PasswordEncoder.class),passwords);
            c.commit();
        }
        var json=bean(tools.jackson.databind.ObjectMapper.class);
        for(var name:List.of("alba","bruno","celia","alba")) {
            var browser=new Browser();browser.csrf();assertEquals(200,browser.login("demo."+name,passwords.get(name)).statusCode());
            var list=browser.get("/api/me/library?studentId=untrusted&universityId=untrusted");assertEquals(200,list.statusCode());
            var rows=json.readTree(list.body());assertEquals(name.equals("alba")?3:1,rows.size());
            assertFalse(list.body().contains("password"));assertFalse(list.body().contains("sourceKey"));assertFalse(list.body().contains("balance"));
            Set<String> progress=new HashSet<>();
            for(var row:rows) {
                progress.add(row.get("progressPercent").isNull()?"null":row.get("progressPercent").decimalValue().stripTrailingZeros().toPlainString());
                var detail=browser.get("/api/me/library/"+row.get("offeringId").asText());assertEquals(200,detail.statusCode());
                var activities=json.readTree(detail.body()).get("activities");assertFalse(activities.isEmpty());
                assertTrue(activities.get(0).has("required"));assertTrue(activities.get(0).has("completed"));
                assertFalse(detail.body().contains("password_hash"));assertFalse(detail.body().contains("studentId"));
            }
            if(name.equals("alba"))assertEquals(Set.of("50","100","null"),progress);
            else if(name.equals("bruno"))assertEquals(Set.of("0"),progress);
            else assertEquals(Set.of("100"),progress);
            String foreign=com.example.steambeta.backend.demo.DemoDataset.id("offering:"+(name.equals("alba")?"redes":"programacion")).toString();
            assertEquals(404,browser.get("/api/me/library/"+foreign).statusCode());
            if(name.equals("alba"))assertEquals(404,browser.get("/api/me/library/"+com.example.steambeta.backend.demo.DemoDataset.id("offering:diseno")).statusCode());
            assertEquals(404,browser.get("/api/me/library/"+UUID.randomUUID()).statusCode());
            browser.csrf();assertEquals(204,browser.post("/api/auth/logout","",true).statusCode());
            assertEquals(401,browser.get("/api/me/library").statusCode());
        }
        try(var c=login("fixture_runtime")) {
            assertEquals("42501",assertThrows(SQLException.class,()->scalar(c,"select count(*) from replica.access_account")).getSQLState());
            assertNull(scalar(c,"select nullif(current_setting('replica.student_id',true),'')"));
        }
        try(var c=login("fixture_academic")) {
            assertEquals("42501",assertThrows(SQLException.class,()->scalar(c,"select account_id from replica.lookup_access_account('demo.alba')")).getSQLState());
        }
    }
    @Test void independentRegistrationLoginAndProfileNeedNoAcademicData() throws Exception {
        String identifier = "member." + UUID.randomUUID();
        String secret = UUID.randomUUID().toString();
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        String payload = json.writeValueAsString(Map.of("login", identifier, "password", secret,
                "alias", "New member", "declaredUniversity", "User declared university",
                "declaredCareer", "Systems engineering", "studentId", upgradedStudent.toString(),
                "universityId", upgradedUniversity.toString(), "role", "ADMIN",
                "institutionalIdentityVerified", true));
        var browser = new Browser();
        assertEquals(401, browser.get("/api/account").statusCode());
        assertEquals(403, browser.register(payload, false).statusCode());
        browser.csrf();
        long studentsBefore = count("select count(*) from replica.student");
        long walletsBefore = count("select count(*) from replica.wallet");
        long enrollmentsBefore = count("select count(*) from replica.enrollment");
        var created = browser.register(payload, true);
        assertEquals(201, created.statusCode());
        UUID accountId = UUID.fromString(json.readTree(created.body()).get("accountId").asText());
        assertEquals(1, json.readTree(created.body()).size());
        assertEquals(409, browser.register(payload, true).statusCode());
        assertEquals(studentsBefore, count("select count(*) from replica.student"));
        assertEquals(walletsBefore, count("select count(*) from replica.wallet"));
        assertEquals(enrollmentsBefore, count("select count(*) from replica.enrollment"));
        assertEquals(1, count("""
                select count(*) from replica.access_account
                where id=? and student_id is null and university_id is null
                """, accountId));
        var accepted = browser.login(identifier, secret);
        assertEquals(200, accepted.statusCode());
        assertTrue(json.readTree(accepted.body()).get("studentId").isNull());
        var profile = browser.get("/api/account");
        assertEquals(200, profile.statusCode());
        var data = json.readTree(profile.body());
        assertEquals(5, data.size());
        assertEquals(accountId.toString(), data.get("accountId").asText());
        assertEquals("New member", data.get("alias").asText());
        assertFalse(data.get("institutionalIdentityVerified").asBoolean());
        assertFalse(profile.body().contains(identifier));
        assertFalse(profile.body().contains(secret));
        assertFalse(profile.body().contains("password"));
        assertEquals(403, browser.get("/api/me/library").statusCode());
        assertEquals(200, browser.get("/api/me").statusCode());
        browser.csrf();
        assertEquals(204, browser.post("/api/auth/logout", "", true).statusCode());
        assertEquals(401, browser.get("/api/account").statusCode());
    }

    @Test void registrationIsAtomicUniqueAndCannotSetAnAcademicIdentity() throws Exception {
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        String identifier = "unique." + UUID.randomUUID();
        var request = new HashMap<String, Object>();
        request.put("login", identifier);
        request.put("password", UUID.randomUUID().toString());
        request.put("alias", "Independent member");
        var first = new Browser();
        var second = new Browser();
        first.csrf();
        second.csrf();
        String payload = json.writeValueAsString(request);
        var outcomes = simultaneous(() -> first.register(payload, true).statusCode(),
                () -> second.register(payload, true).statusCode());
        assertEquals(Set.of(201, 409), new HashSet<>(outcomes));
        assertEquals(1, count("select count(*) from replica.access_account where login_identifier=?", identifier));
        String invalidLogin = "invalid." + UUID.randomUUID();
        request.put("login", invalidLogin);
        request.put("alias", "x");
        assertEquals(400, first.register(json.writeValueAsString(request), true).statusCode());
        assertEquals(0, count("select count(*) from replica.access_account where login_identifier=?", invalidLogin));
        request.put("alias", "Valid alias");
        request.put("password", "short");
        assertEquals(400, first.register(json.writeValueAsString(request), true).statusCode());
        request.put("password", "a".repeat(73));
        assertEquals(400, first.register(json.writeValueAsString(request), true).statusCode());
        assertEquals(0, count("select count(*) from replica.access_account where login_identifier=?", invalidLogin));
        // Even a privileged function failure after the account INSERT rolls it back.
        try (var c = login("fixture_runtime")) {
            assertEquals("23514", assertThrows(SQLException.class, () -> scalar(c,
                    "select replica.register_account(?, ?, ?, null, null)",
                    invalidLogin, "fixture-unused-hash", "x")).getSQLState());
            assertEquals("42501", assertThrows(SQLException.class, () -> scalar(c,
                    "select count(*) from replica.account_profile")).getSQLState());
        }
        assertEquals(0, count("select count(*) from replica.access_account where login_identifier=?", invalidLogin));
        try (var c = admin()) {
            assertEquals("23514", assertThrows(SQLException.class, () -> execute(c, """
                    insert into replica.access_account(login_identifier,password_hash,student_id)
                    values (?, 'unused', ?)
                    """, invalidLogin, upgradedStudent)).getSQLState());
        }
    }

    @Test void migrationPreservesExistingAccountsAndBackfillsTheirPublicAlias() throws Exception {
        assertEquals(1, count("select count(*) from replica_meta.flyway_schema_history where success and version='3'"));
        assertEquals(1, count("""
                select count(*) from replica.access_account a
                join replica.account_profile p on p.account_id=a.id
                where a.id=? and a.university_id=? and a.student_id=?
                  and a.password_hash='fixture-unused-hash' and p.alias='Existing alias'
                  and p.declared_university is null and p.declared_career is null
                """, upgradedAccount, upgradedUniversity, upgradedStudent));
    }

    private record CommunityAccount(String login, String password, UUID id, Browser browser) {}

    private CommunityAccount communityAccount(String alias) throws Exception {
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        String identifier = "pilot." + UUID.randomUUID();
        String secret = UUID.randomUUID().toString();
        var browser = new Browser();
        browser.csrf();
        var created = browser.register(json.writeValueAsString(Map.of(
                "login", identifier, "password", secret, "alias", alias)), true);
        assertEquals(201, created.statusCode());
        UUID accountId = UUID.fromString(json.readTree(created.body()).get("accountId").asText());
        assertEquals(200, browser.login(identifier, secret).statusCode());
        browser.csrf();
        return new CommunityAccount(identifier, secret, accountId, browser);
    }

    private UUID community() throws Exception {
        UUID communityId = UUID.randomUUID();
        try (var c = admin()) {
            execute(c, """
                    insert into replica.community(id,slug,name,description,rules)
                    values (?,?,'Pilot community','Test group','Respect other members')
                    """, communityId, "pilot-" + communityId);
        }
        return communityId;
    }

    private void join(UUID communityId, CommunityAccount account, String role) throws Exception {
        try (var c = admin()) {
            execute(c, "insert into replica.community_membership(community_id,account_id,role) values (?,?,?)",
                    communityId, account.id(), role);
        }
    }

    private String postPayload(UUID requestKey, String title, String body) throws Exception {
        return bean(tools.jackson.databind.ObjectMapper.class).writeValueAsString(Map.of(
                "requestKey", requestKey, "title", title, "body", body,
                "authorAccountId", upgradedAccount, "role", "ADMIN"));
    }

    @Test void communityMembersSharePostsAndOtherAccountsCannotAccessDirectRoutes() throws Exception {
        long studentsBefore = count("select count(*) from replica.student");
        var first = communityAccount("First pilot member");
        var second = communityAccount("Second pilot member");
        var outside = communityAccount("Other community administrator");
        UUID pilot = community();
        UUID other = community();
        join(pilot, first, "MEMBER");
        join(pilot, second, "MEMBER");
        join(other, outside, "ADMIN");
        String path = "/api/communities/" + pilot + "/posts";
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        assertEquals(401, new Browser().get("/api/me/communities").statusCode());
        assertEquals(401, new Browser().get(path).statusCode());
        var mine = first.browser().get("/api/me/communities?accountId=" + outside.id());
        assertEquals(200, mine.statusCode());
        assertEquals(pilot.toString(), json.readTree(mine.body()).get(0).get("id").asText());
        assertEquals(1, json.readTree(mine.body()).size());
        var empty = communityAccount("Member without membership");
        assertTrue(json.readTree(empty.browser().get("/api/me/communities").body()).isEmpty());
        assertEquals(404, empty.browser().get(path).statusCode());
        assertEquals(404, outside.browser().get(path).statusCode());
        String payload = postPayload(UUID.randomUUID(), "How do sessions work?", "A question shared with the pilot.");
        assertEquals(404, outside.browser().jsonPost(path, payload, true).statusCode());
        assertEquals(404, empty.browser().jsonPost(path, payload, true).statusCode());
        assertEquals(403, first.browser().jsonPost(path, payload, false).statusCode());
        var created = first.browser().jsonPost(path, payload, true);
        assertEquals(201, created.statusCode());
        assertEquals(first.id().toString(), json.readTree(created.body()).get("authorAccountId").asText());
        var read = second.browser().get(path);
        assertEquals(200, read.statusCode());
        var posts = json.readTree(read.body()).get("posts");
        assertEquals(1, posts.size());
        assertEquals("A question shared with the pilot.", posts.get(0).get("body").asText());
        assertEquals("First pilot member", posts.get(0).get("authorAlias").asText());
        assertEquals(12, posts.get(0).size());
        assertFalse(read.body().contains("password"));
        assertFalse(read.body().contains(first.login()));
        assertFalse(read.body().contains("studentId"));
        assertFalse(read.body().contains("balance"));
        assertEquals(studentsBefore, count("select count(*) from replica.student"));
        assertEquals(204, first.browser().post("/api/auth/logout", "", true).statusCode());
        assertEquals(401, first.browser().get(path).statusCode());
        first.browser().csrf();
        assertEquals(200, first.browser().login(outside.login(), outside.password()).statusCode());
        assertEquals(404, first.browser().get(path).statusCode());
        var changed = json.readTree(first.browser().get("/api/me/communities").body());
        assertEquals(1, changed.size());
        assertEquals(other.toString(), changed.get(0).get("id").asText());
        try (var c = login("fixture_runtime")) {
            assertEquals("42501", assertThrows(SQLException.class, () -> scalar(c,
                    "select count(*) from replica.community_post")).getSQLState());
        }
    }

    @Test void communityPagesAreChronologicalStableAndMembershipRevocationTakesEffect() throws Exception {
        var member = communityAccount("Pagination member");
        UUID pilot = community();
        join(pilot, member, "MEMBER");
        String path = "/api/communities/" + pilot + "/posts";
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        for (int i = 0; i < 3; i++) {
            assertEquals(201, member.browser().jsonPost(path,
                    postPayload(UUID.randomUUID(), "Question " + i, "Content"), true).statusCode());
        }
        // Equal timestamps exercise the UUID tie-breaker as well as the cursor.
        try (var c = admin()) {
            execute(c, "update replica.community_post set created_at='2026-01-01T00:00:00Z' where community_id=?", pilot);
        }
        var first = json.readTree(member.browser().get(path + "?limit=2").body());
        assertEquals(2, first.get("posts").size());
        String cursor = "?limit=2&beforeTime=" + java.net.URLEncoder.encode(first.get("nextBeforeTime").asText(),
                java.nio.charset.StandardCharsets.UTF_8) + "&beforeId=" + first.get("nextBeforeId").asText();
        var fresh = member.browser().jsonPost(path,
                postPayload(UUID.randomUUID(), "Newest question", "New content"), true);
        assertEquals(201, fresh.statusCode());
        var older = json.readTree(member.browser().get(path + cursor).body());
        assertEquals(1, older.get("posts").size());
        assertTrue(older.get("nextBeforeTime").isNull());
        var seen = new HashSet<String>();
        first.get("posts").forEach(post -> seen.add(post.get("id").asText()));
        assertTrue(seen.add(older.get("posts").get(0).get("id").asText()));
        var newest = json.readTree(member.browser().get(path + "?limit=2").body());
        assertEquals("Newest question", newest.get("posts").get(0).get("title").asText());
        assertEquals(400, member.browser().get(path + "?limit=0").statusCode());
        assertEquals(400, member.browser().get(path + "?limit=51").statusCode());
        assertEquals(400, member.browser().get(path + "?beforeId=" + UUID.randomUUID()).statusCode());
        try (var c = admin()) {
            execute(c, "update replica.community_membership set active=false where community_id=? and account_id=?",
                    pilot, member.id());
        }
        assertEquals(404, member.browser().get(path).statusCode());
        assertEquals(404, member.browser().jsonPost(path,
                postPayload(UUID.randomUUID(), "Denied post", "Content"), true).statusCode());
    }

    @Test void openCommunitiesCanBeCreatedAndJoinedWithoutBypassingRemoval() throws Exception {
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        var owner = communityAccount("Community owner"); var guest = communityAccount("Community guest");
        String draft = "{\"name\":\"  Graph club  \",\"description\":\"\",\"rules\":\"Be kind\",\"open\":%s}";
        assertEquals(403, owner.browser().jsonPost("/api/communities", draft.formatted(true), false).statusCode());
        assertEquals(400, owner.browser().jsonPost("/api/communities", draft.formatted(true).replace("Graph club", "x"), true).statusCode());
        var response = owner.browser().jsonPost("/api/communities", draft.formatted(true), true);
        assertEquals(201, response.statusCode());
        var created = json.readTree(response.body());
        assertEquals("ADMIN", created.get("role").asText()); assertEquals("Graph club", created.get("name").asText());
        String id = created.get("id").asText(), join = "/api/communities/" + id + "/membership";
        String closed = json.readTree(owner.browser().jsonPost("/api/communities", draft.formatted(false), true).body()).get("id").asText();
        var listed = guest.browser().get("/api/communities").body();
        assertTrue(listed.contains(id)); assertFalse(listed.contains(closed));
        assertFalse(owner.browser().get("/api/communities").body().contains(id));
        assertEquals(404, guest.browser().jsonMethod("PUT", "/api/communities/" + closed + "/membership", null, true).statusCode());
        for (var reply : simultaneous(() -> guest.browser().jsonMethod("PUT", join, null, true),
                () -> guest.browser().jsonMethod("PUT", join, null, true))) assertEquals(200, reply.statusCode());
        assertEquals("MEMBER", json.readTree(guest.browser().jsonMethod("PUT", join, null, true).body()).get("role").asText());
        for (String state : List.of("SUSPENDED", "REMOVED")) {
            try (var db = admin()) {
                execute(db, "update replica.community_membership set state=? where community_id=? and account_id=?", state, UUID.fromString(id), guest.id());
            }
            assertEquals(404, guest.browser().jsonMethod("PUT", join, null, true).statusCode());
            assertFalse(guest.browser().get("/api/communities").body().contains(id));
        }
    }

    @Test void leavingKeepsAnAdministratorAllowsReturnAndArchivesWhenEmpty() throws Exception {
        var owner = communityAccount("Leaving owner"); var guest = communityAccount("Leaving guest");
        UUID c = community(); join(c, owner, "ADMIN"); join(c, guest, "MEMBER");
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        String root = "/api/communities/" + c, membership = root + "/membership";
        assertEquals(403, guest.browser().jsonMethod("DELETE", membership, null, false).statusCode());
        var refused = owner.browser().jsonMethod("DELETE", membership, null, true);
        assertEquals(409, refused.statusCode()); assertTrue(refused.body().contains("last_administrator"));
        assertEquals(200, owner.browser().get(root + "/posts").statusCode());
        assertEquals(204, guest.browser().jsonMethod("DELETE", membership, null, true).statusCode());
        assertEquals(404, guest.browser().get(root + "/posts").statusCode());
        assertEquals(404, guest.browser().jsonMethod("PUT", membership, null, true).statusCode());
        assertFalse(json.readTree(owner.browser().get(root + "/administration").body()).get("community").get("open").asBoolean());
        String open = "{\"name\":\"Reopened\",\"description\":\"\",\"rules\":\"Rules\",\"version\":%d%s}";
        assertEquals(404, guest.browser().jsonMethod("PUT", root, open.formatted(0, ",\"open\":true"), true).statusCode());
        assertEquals(204, owner.browser().jsonMethod("PUT", root, open.formatted(0, ",\"open\":true"), true).statusCode());
        assertEquals(204, owner.browser().jsonMethod("PUT", root, open.formatted(1, ""), true).statusCode());
        assertEquals(200, guest.browser().jsonMethod("PUT", membership, null, true).statusCode(), "Omitting open keeps it open");
        try (var db = admin()) {
            execute(db, "update replica.community_membership set state='SUSPENDED' where community_id=? and account_id=?", c, guest.id());
        }
        assertEquals(404, guest.browser().jsonMethod("DELETE", membership, null, true).statusCode(), "A suspension cannot be erased by leaving");
        assertEquals(204, owner.browser().jsonMethod("DELETE", membership, null, true).statusCode());
        assertEquals(0, count("select count(*) from replica.community where id=? and active", c));
    }

    @Test void concurrentDeparturesNeverLeaveMembersWithoutAdministrator() throws Exception {
        var first = communityAccount("First admin"); var second = communityAccount("Second admin"); var member = communityAccount("Remaining");
        UUID c = community(); join(c, first, "ADMIN"); join(c, second, "ADMIN"); join(c, member, "MEMBER");
        String path = "/api/communities/" + c + "/membership";
        var replies = simultaneous(() -> first.browser().jsonMethod("DELETE", path, null, true),
                () -> second.browser().jsonMethod("DELETE", path, null, true));
        assertEquals(List.of(204, 409), replies.stream().map(java.net.http.HttpResponse::statusCode).sorted().toList());
        assertEquals(1, count("select count(*) from replica.community_membership where community_id=? and role='ADMIN' and active", c));
    }

    @Test void passwordChangeRequiresTheCurrentOneAndReplacesIt() throws Exception {
        var account = communityAccount("Password owner"); String next = "replacement-" + UUID.randomUUID();
        var json = bean(tools.jackson.databind.ObjectMapper.class); String path = "/api/account/password";
        String valid = json.writeValueAsString(Map.of("current", account.password(), "replacement", next));
        assertEquals(403, account.browser().jsonMethod("PUT", path, valid, false).statusCode());
        for (String rejected : List.of("{}", json.writeValueAsString(Map.of("current", "wrong-password", "replacement", next)),
                json.writeValueAsString(Map.of("current", account.password(), "replacement", "short")),
                json.writeValueAsString(Map.of("current", account.password(), "replacement", "ñ".repeat(37)))))
            assertEquals(400, account.browser().jsonMethod("PUT", path, rejected, true).statusCode());
        assertEquals(204, account.browser().jsonMethod("PUT", path, valid, true).statusCode());
        var fresh = new Browser(); fresh.csrf();
        assertEquals(401, fresh.login(account.login(), account.password()).statusCode());
        assertEquals(200, fresh.login(account.login(), next).statusCode());
    }

    @Test void dailyReportCountsOnlyThisCommunityAndVisibleContent() throws Exception {
        var author = communityAccount("Report author"); var voter = communityAccount("Report voter"); var outsider = communityAccount("Outsider");
        UUID c = community(), other = community();
        for (UUID each : List.of(c, other)) { join(each, author, "MEMBER"); join(each, voter, "MEMBER"); }
        var json = bean(tools.jackson.databind.ObjectMapper.class); String report = "/api/communities/" + c + "/report";
        assertEquals(404, outsider.browser().get(report).statusCode());
        for (UUID each : List.of(c, c, c, other)) {
            String posts = "/api/communities/" + each + "/posts";
            String id = json.readTree(author.browser().jsonPost(posts, postPayload(UUID.randomUUID(), "Report post", "Body"), true).body()).get("id").asText();
            assertEquals(200, voter.browser().jsonMethod("PUT", posts + "/" + id + "/vote", "{\"value\":1}", true).statusCode());
        }
        try (var db = admin()) {
            execute(db, "update replica.community_post set status='HIDDEN' where id=(select id from replica.community_post where community_id=? order by id limit 1)", c);
            execute(db, "update replica.community_post set created_at=now()-interval '2 days' where id=(select id from replica.community_post where community_id=? and status='ACTIVE' order by id limit 1)", c);
        }
        var data = json.readTree(voter.browser().get(report).body());
        assertEquals(1, data.get("produced").asInt()); assertEquals(5, data.get("quota").asInt()); assertEquals(2, data.get("staff").asInt());
        assertEquals(author.id().toString(), data.get("ranking").get(0).get("accountId").asText());
        assertEquals(2, data.get("ranking").get(0).get("energy").asInt());
        assertEquals(0, data.get("ranking").get(1).get("energy").asInt());
    }

    @Test void avatarIsValidatedAndVisibleOnProfileAndPosts() throws Exception {
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        var author = communityAccount("Avatar author"); var peer = communityAccount("Avatar peer");
        UUID c = community(); join(c, author, "MEMBER"); join(c, peer, "MEMBER");
        assertEquals(403, author.browser().jsonMethod("PUT", "/api/account/avatar", "{\"avatar\":\"3-0-0-0-0-0\"}", false).statusCode());
        for (String invalid : List.of("{}", "{\"avatar\":\"3-0-0\"}", "{\"avatar\":\"<svg/>\"}"))
            assertEquals(400, author.browser().jsonMethod("PUT", "/api/account/avatar", invalid, true).statusCode());
        assertEquals(204, author.browser().jsonMethod("PUT", "/api/account/avatar", "{\"avatar\":\"3-0-1-0-2-4\"}", true).statusCode());
        assertEquals("3-0-1-0-2-4", json.readTree(peer.browser().get("/api/profiles/" + author.id()).body()).get("avatar").asText());
        String posts = "/api/communities/" + c + "/posts";
        assertEquals(201, author.browser().jsonPost(posts, postPayload(UUID.randomUUID(), "Avatar post", "Body"), true).statusCode());
        assertEquals("3-0-1-0-2-4", json.readTree(peer.browser().get(posts).body()).get("posts").get(0).get("authorAvatar").asText());
        String comments = posts + "/" + json.readTree(peer.browser().get(posts).body()).get("posts").get(0).get("id").asText() + "/comments";
        assertEquals("3-0-1-0-2-4", json.readTree(author.browser().jsonPost(comments, "{\"body\":\"Reply\"}", true).body()).get("authorAvatar").asText());
        assertEquals("3-0-1-0-2-4", json.readTree(peer.browser().get(comments).body()).get(0).get("authorAvatar").asText());
    }

    @Test void communityPostRetriesAreIdempotentAndInvalidContentIsRejected() throws Exception {
        var member = communityAccount("Retry member");
        UUID pilot = community();
        join(pilot, member, "MEMBER");
        String path = "/api/communities/" + pilot + "/posts";
        var json = bean(tools.jackson.databind.ObjectMapper.class);
        UUID key = UUID.randomUUID();
        String payload = postPayload(key, "One question", "Once only");
        var replies = simultaneous(() -> member.browser().jsonPost(path, payload, true),
                () -> member.browser().jsonPost(path, payload, true));
        assertEquals(201, replies.getFirst().statusCode());
        assertEquals(201, replies.getLast().statusCode());
        assertEquals(json.readTree(replies.getFirst().body()).get("id"),
                json.readTree(replies.getLast().body()).get("id"));
        assertEquals(1, count("select count(*) from replica.community_post where community_id=?", pilot));
        assertEquals(409, member.browser().jsonPost(path, postPayload(key, "Changed question", "Once only"), true).statusCode());
        assertEquals(400, member.browser().jsonPost(path, postPayload(UUID.randomUUID(), "x", "Body"), true).statusCode());
        assertEquals(400, member.browser().jsonPost(path, postPayload(UUID.randomUUID(), "Valid title", " "), true).statusCode());
        assertEquals(400, member.browser().jsonPost(path, postPayload(UUID.randomUUID(), "Valid title", "a".repeat(10001)), true).statusCode());
        assertEquals(1, count("select count(*) from replica.community_post where community_id=?", pilot));
        try (var c = admin()) {
            execute(c, "update replica.access_account set enabled=false where id=?", member.id());
        }
        assertEquals(401, member.browser().get("/api/me/communities").statusCode());
    }

    @Test void communityConversationOwnershipReportsModerationAndTombstonesAreEnforced() throws Exception {
        var author=communityAccount("Conversation author");
        var member=communityAccount("Conversation member");
        var moderator=communityAccount("Community moderator");
        var outsider=communityAccount("Unrelated moderator");
        UUID pilot=community(), other=community();
        join(pilot,author,"MEMBER");join(pilot,member,"MEMBER");join(pilot,moderator,"MODERATOR");join(other,outsider,"MODERATOR");
        var json=bean(tools.jackson.databind.ObjectMapper.class);
        String postsPath="/api/communities/"+pilot+"/posts";
        var created=author.browser().jsonPost(postsPath,postPayload(UUID.randomUUID(),"Question title","Question body"),true);
        assertEquals(201,created.statusCode());
        UUID postId=UUID.fromString(json.readTree(created.body()).get("id").asText());
        String commentsPath=postsPath+"/"+postId+"/comments";
        var comment=member.browser().jsonPost(commentsPath,"{\"body\":\"Helpful reply\",\"authorAccountId\":\""+outsider.id()+"\"}",true);
        assertEquals(201,comment.statusCode());
        UUID commentId=UUID.fromString(json.readTree(comment.body()).get("id").asText());
        assertEquals(member.id().toString(),json.readTree(comment.body()).get("authorAccountId").asText());

        String commentRoute="/api/communities/"+pilot+"/comments/"+commentId;
        assertEquals(404,author.browser().jsonMethod("PATCH",commentRoute,"{\"body\":\"forged edit\"}",true).statusCode());
        assertEquals(404,author.browser().jsonMethod("DELETE",commentRoute,null,true).statusCode());
        assertEquals(200,member.browser().jsonMethod("PATCH",commentRoute,"{\"body\":\"Edited reply\"}",true).statusCode());
        assertEquals(204,member.browser().jsonMethod("DELETE",commentRoute,null,true).statusCode());
        var deletedComment=json.readTree(member.browser().get(commentsPath).body()).get(0);
        assertEquals("DELETED",deletedComment.get("status").asText());assertTrue(deletedComment.get("body").isNull());

        String reportPath="/api/communities/"+pilot+"/reports";
        assertEquals(404,author.browser().jsonPost(reportPath,"{\"targetType\":\"POST\",\"targetId\":\""+postId+"\",\"reason\":\"Self report\"}",true).statusCode());
        var reported=member.browser().jsonPost(reportPath,"{\"targetType\":\"POST\",\"targetId\":\""+postId+"\",\"reason\":\"Contains private information\"}",true);
        assertEquals(201,reported.statusCode());
        assertEquals(409,member.browser().jsonPost(reportPath,"{\"targetType\":\"POST\",\"targetId\":\""+postId+"\",\"reason\":\"Duplicate report\"}",true).statusCode());
        String queue="/api/communities/"+pilot+"/moderation/reports";
        assertEquals(404,member.browser().get(queue).statusCode());assertEquals(404,outsider.browser().get(queue).statusCode());
        var reports=json.readTree(moderator.browser().get(queue).body());assertEquals(1,reports.size());
        UUID reportId=UUID.fromString(reports.get(0).get("id").asText());
        String hidePath="/api/communities/"+pilot+"/moderation/hide";
        assertEquals(404,member.browser().jsonPost(hidePath,"{\"targetType\":\"POST\",\"targetId\":\""+postId+"\",\"reason\":\"Hide it\"}",true).statusCode());
        assertEquals(204,moderator.browser().jsonPost("/api/communities/"+pilot+"/moderation/reports/"+reportId+"/hide",
                "{\"decision\":\"RESOLVED\",\"note\":\"Content hidden after review\"}",true).statusCode());
        assertEquals(404,author.browser().jsonMethod("PATCH",postsPath+"/"+postId,"{\"title\":\"Edited after hide\",\"body\":\"Must not unhide\"}",true).statusCode());
        assertEquals(0,json.readTree(member.browser().get(postsPath).body()).get("posts").size());
        assertTrue(json.readTree(moderator.browser().get(queue).body()).isEmpty());

        var commentTarget=author.browser().jsonPost(postsPath,postPayload(UUID.randomUUID(),"Comment report","Parent for comment"),true);
        UUID commentPost=UUID.fromString(json.readTree(commentTarget.body()).get("id").asText());
        String commentTargetPath=postsPath+"/"+commentPost+"/comments";
        var activeComment=member.browser().jsonPost(commentTargetPath,"{\"body\":\"Comment to moderate\"}",true);
        UUID activeCommentId=UUID.fromString(json.readTree(activeComment.body()).get("id").asText());
        assertEquals(201,author.browser().jsonPost(reportPath,"{\"targetType\":\"COMMENT\",\"targetId\":\""+activeCommentId+"\",\"reason\":\"Please review this reply\"}",true).statusCode());
        var commentReports=json.readTree(moderator.browser().get(queue).body());
        UUID commentReportId=UUID.fromString(commentReports.get(0).get("id").asText());
        assertEquals(204,moderator.browser().jsonPost("/api/communities/"+pilot+"/moderation/reports/"+commentReportId+"/hide",
                "{\"decision\":\"RESOLVED\",\"note\":\"Reply hidden after review\"}",true).statusCode());
        var hiddenComment=json.readTree(member.browser().get(commentTargetPath).body()).get(0);
        assertEquals("HIDDEN",hiddenComment.get("status").asText());assertTrue(hiddenComment.get("body").isNull());
        assertEquals(404,member.browser().jsonMethod("PATCH","/api/communities/"+pilot+"/comments/"+activeCommentId,
                "{\"body\":\"Trying to unhide by editing\"}",true).statusCode());

        var conversation=author.browser().jsonPost(postsPath,postPayload(UUID.randomUUID(),"Conversation remains","Parent text"),true);
        UUID parent=UUID.fromString(json.readTree(conversation.body()).get("id").asText());
        String parentComments=postsPath+"/"+parent+"/comments";
        assertEquals(201,member.browser().jsonPost(parentComments,"{\"body\":\"Preserved reply\"}",true).statusCode());
        String parentRoute=postsPath+"/"+parent;
        assertEquals(404,member.browser().jsonMethod("PATCH",parentRoute,"{\"title\":\"Not owner\",\"body\":\"Nope\"}",true).statusCode());
        assertEquals(204,author.browser().jsonMethod("DELETE",parentRoute,null,true).statusCode());
        var page=json.readTree(member.browser().get(postsPath).body()).get("posts");
        var tombstone=java.util.stream.StreamSupport.stream(page.spliterator(),false)
                .filter(node->parent.toString().equals(node.get("id").asText())).findFirst().orElseThrow();
        assertEquals("DELETED",tombstone.get("status").asText());assertTrue(tombstone.get("body").isNull());
        assertEquals(1,tombstone.get("commentCount").asInt());
        assertEquals("Preserved reply",json.readTree(member.browser().get(parentComments).body()).get(0).get("body").asText());
        assertEquals(404,member.browser().jsonPost(parentComments,"{\"body\":\"New response after delete\"}",true).statusCode());
        assertTrue(count("select count(*) from replica.community_moderation_event where community_id=?",pilot)>=2);
    }

    @Test void moderatorInOneCommunityIsOnlyMemberElsewhereAndHiddenCommentsDoNotCount() throws Exception {
        var moderator=communityAccount("Scoped moderator");
        var author=communityAccount("Boundary author");
        var empty=communityAccount("No memberships");
        UUID a=community(),b=community();
        join(a,moderator,"MODERATOR");join(b,moderator,"MEMBER");join(b,author,"MEMBER");
        var json=bean(tools.jackson.databind.ObjectMapper.class);
        String root="/api/communities/"+b;
        var post=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Boundary test","Visible content"),true);
        assertEquals(201,post.statusCode());
        String id=json.readTree(post.body()).get("id").asText();
        String payload=json.writeValueAsString(Map.of("targetType","POST","targetId",id,"reason","Boundary check"));
        assertEquals(404,moderator.browser().get(root+"/moderation/reports").statusCode());
        assertEquals(404,moderator.browser().jsonPost(root+"/moderation/hide",payload,true).statusCode());
        assertEquals(404,empty.browser().get(root+"/posts/"+id+"/comments").statusCode());
        assertEquals(404,empty.browser().jsonPost(root+"/posts/"+id+"/comments","{\"body\":\"Unauthorized\"}",true).statusCode());

        UUID conversation=community();join(conversation,moderator,"MODERATOR");join(conversation,author,"MEMBER");
        root="/api/communities/"+conversation;
        var visible=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Counter test","Visible parent"),true);
        id=json.readTree(visible.body()).get("id").asText();
        var comment=author.browser().jsonPost(root+"/posts/"+id+"/comments","{\"body\":\"To hide\"}",true);
        assertEquals(201,comment.statusCode());
        String commentId=json.readTree(comment.body()).get("id").asText();
        assertEquals(1,json.readTree(author.browser().get(root+"/posts").body()).get("posts").get(0).get("commentCount").asInt());
        assertEquals(204,moderator.browser().jsonPost(root+"/moderation/hide",json.writeValueAsString(Map.of(
                "targetType","COMMENT","targetId",commentId,"reason","Confirmed rule violation")),true).statusCode());
        assertEquals(0,json.readTree(author.browser().get(root+"/posts").body()).get("posts").get(0).get("commentCount").asInt());
        assertEquals(400,moderator.browser().jsonPost(root+"/moderation/reports/"+UUID.randomUUID()+"/resolution",
                "{\"note\":\"Missing decision\"}",true).statusCode());
    }

    @Test void moderationQueueFiltersBeforeStableCursorPagingAndNeverExposesReportersToMembers() throws Exception {
        var author=communityAccount("Queue author");var reporter=communityAccount("Private reporter");
        var mod=communityAccount("Queue moderator");var outsider=communityAccount("Foreign moderator");
        UUID c=community(),other=community();join(c,author,"MEMBER");join(c,reporter,"MEMBER");join(c,mod,"MODERATOR");join(other,outsider,"MODERATOR");
        UUID first=moderationReport(c,author,reporter,false),second=moderationReport(c,author,reporter,false);
        UUID resolved=moderationReport(c,author,reporter,false),dismissed=moderationReport(c,author,reporter,false);
        assertEquals("OK",finishReport(c,mod.id(),resolved,"RESOLVED","Resolved after review",false));
        assertEquals("OK",finishReport(c,mod.id(),dismissed,"DISMISSED","Dismissed after review",false));
        try(var connection=admin()){execute(connection,"update replica.community_report set created_at='2026-01-01T00:00:00Z' where community_id=?",c);}
        String queue="/api/communities/"+c+"/moderation/reports";var json=bean(tools.jackson.databind.ObjectMapper.class);
        for(var denied:List.of(author,reporter,outsider)) {
            var response=denied.browser().get(queue+"?page=true&limit=1");assertEquals(404,response.statusCode());
            assertFalse(response.body().contains("Private reporter"));assertFalse(response.body().contains("reporterAlias"));
            assertEquals(404,denied.browser().get(queue+"?page=true&limit=0&status=INVALID").statusCode());
        }
        assertEquals(2,json.readTree(mod.browser().get(queue).body()).size());
        var page=json.readTree(mod.browser().get(queue+"?page=true&limit=1").body());
        assertEquals(1,page.get("items").size());assertTrue(page.get("hasMore").asBoolean());
        assertEquals("OPEN",page.get("items").get(0).get("status").asText());
        String cursor="&beforeTime="+java.net.URLEncoder.encode(page.get("nextTime").asText(),java.nio.charset.StandardCharsets.UTF_8)+"&beforeId="+page.get("nextId").asText();
        UUID inserted=moderationReport(c,author,reporter,false);
        var next=json.readTree(mod.browser().get(queue+"?page=true&limit=1"+cursor).body());
        assertEquals(1,next.get("items").size());assertFalse(next.get("hasMore").asBoolean());assertTrue(next.get("nextTime").isNull());
        Set<String> traversed=Set.of(page.get("items").get(0).get("id").asText(),next.get("items").get(0).get("id").asText());
        assertEquals(Set.of(first.toString(),second.toString()),traversed);assertFalse(traversed.contains(inserted.toString()));
        String expectedFirst=first.toString().compareTo(second.toString())>0?first.toString():second.toString();
        assertEquals(expectedFirst,page.get("items").get(0).get("id").asText());
        for(String state:List.of("RESOLVED","DISMISSED")) {
            var filtered=json.readTree(mod.browser().get(queue+"?page=true&status="+state).body());
            assertEquals(1,filtered.get("items").size());assertEquals(state,filtered.get("items").get(0).get("status").asText());
        }
        assertEquals(400,mod.browser().get(queue+"?page=true&limit=51").statusCode());
        assertEquals(400,mod.browser().get(queue+"?page=true&limit=0").statusCode());
        assertEquals(400,mod.browser().get(queue+"?page=true&status=INVALID").statusCode());
        assertEquals(400,mod.browser().get(queue+"?page=true&beforeId="+first).statusCode());
    }

    @Test void concurrentModerationAcceptsOnlyExactRetriesAndAuditsEachTransitionOnce() throws Exception {
        var author=communityAccount("Race author");var reporter=communityAccount("Race reporter");
        var mod=communityAccount("Race moderator");var second=communityAccount("Second race moderator");
        UUID c=community();join(c,author,"MEMBER");join(c,reporter,"MEMBER");join(c,mod,"MODERATOR");join(c,second,"MODERATOR");
        UUID report=moderationReport(c,author,reporter,false);
        assertEquals(List.of("OK","OK"),simultaneous(
                ()->finishReport(c,mod.id(),report,"RESOLVED","Same accepted note",true),
                ()->finishReport(c,mod.id(),report,"RESOLVED","Same accepted note",true)));
        assertEquals(2,count("select count(*) from replica.community_moderation_event where report_id=?",report));
        assertEquals("P1409",finishReport(c,second.id(),report,"RESOLVED","Same accepted note",true));
        assertEquals("P1409",finishReport(c,mod.id(),report,"RESOLVED","Different note",true));
        assertEquals("P1409",finishReport(c,mod.id(),report,"RESOLVED","Same accepted note",false));
        var plain=moderationReport(c,author,reporter,false);
        assertEquals("OK",finishReport(c,mod.id(),plain,"RESOLVED","Plain resolution",false));
        assertEquals("OK",finishReport(c,mod.id(),plain,"RESOLVED","Plain resolution",false));
        assertEquals("P1409",finishReport(c,mod.id(),plain,"RESOLVED","Plain resolution",true));
        assertEquals(1,count("select count(*) from replica.community_moderation_event where report_id=?",plain));
        UUID competing=moderationReport(c,author,reporter,true);
        assertEquals(Set.of("OK","P1409"),new HashSet<>(simultaneous(
                ()->finishReport(c,mod.id(),competing,"RESOLVED","Hide racing decision",true),
                ()->finishReport(c,second.id(),competing,"DISMISSED","Dismiss racing decision",false))));
        assertEquals(1,count("select count(*) from replica.community_moderation_event where report_id=? and action in ('RESOLVE_REPORT','DISMISS_REPORT')",competing));
        String path="/api/communities/"+c+"/moderation/reports/"+report+"/resolution";
        assertEquals(409,mod.browser().jsonPost(path,"{\"decision\":\"DISMISSED\",\"note\":\"Different HTTP decision\"}",true).statusCode());
    }

    @Test void reportedDeletedAndHiddenContentCanBeResolvedWithoutResurrectionOrDuplicateHideEvents() throws Exception {
        var author=communityAccount("Tombstone author");var reporter=communityAccount("Tombstone reporter");var mod=communityAccount("Tombstone moderator");
        UUID c=community();join(c,author,"MEMBER");join(c,reporter,"MEMBER");join(c,mod,"MODERATOR");
        for(boolean comment:List.of(false,true))for(String state:List.of("DELETED","HIDDEN")) {
            UUID report=moderationReport(c,author,reporter,comment);String table=comment?"community_comment":"community_post",column=comment?"comment_id":"post_id";
            try(var connection=admin()) {
                execute(connection,"update replica."+table+" set status=?,body=case when ?='DELETED' then null else body end where id=(select "+column+" from replica.community_report where id=?)",state,state,report);
            }
            assertEquals("OK",finishReport(c,mod.id(),report,"RESOLVED","Target already unavailable",true));
            assertEquals("OK",finishReport(c,mod.id(),report,"RESOLVED","Target already unavailable",true));
            assertEquals(1,count("select count(*) from replica.community_moderation_event where report_id=?",report));
            try(var connection=admin()) {
                assertEquals(state,scalar(connection,"select status from replica."+table+" where id=(select "+column+" from replica.community_report where id=?)",report));
                var body=scalar(connection,"select body from replica."+table+" where id=(select "+column+" from replica.community_report where id=?)",report);
                if(state.equals("DELETED"))assertNull(body);else assertNotNull(body);
            }
            var queue=bean(tools.jackson.databind.ObjectMapper.class).readTree(mod.browser().get("/api/communities/"+c+"/moderation/reports?page=true&status=RESOLVED").body());
            var item=java.util.stream.StreamSupport.stream(queue.get("items").spliterator(),false)
                    .filter(row->row.get("id").asText().equals(report.toString())).findFirst().orElseThrow();
            assertTrue(item.get("content").isNull(),"History redacts hidden/deleted body even when still stored");
        }
    }

    @Test void suspensionIsAdminOnlyAndImmediatelyRevokesOpenSessionsWhilePreservingLastAdmin() throws Exception {
        var admin=communityAccount("Policy admin");var other=communityAccount("Other policy admin");
        var mod=communityAccount("Policy moderator");var member=communityAccount("Policy member");
        UUID c=community();join(c,admin,"ADMIN");join(c,other,"ADMIN");join(c,mod,"MODERATOR");join(c,member,"MEMBER");
        String root="/api/communities/"+c;var json=bean(tools.jackson.databind.ObjectMapper.class);
        for(var target:List.of(admin,other,mod,member))assertEquals(404,mod.browser().jsonMethod("PUT",root+"/members",
                json.writeValueAsString(Map.of("accountId",target.id(),"role",target==member?"MEMBER":target==mod?"MODERATOR":"ADMIN","state","SUSPENDED")),true).statusCode());
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",json.writeValueAsString(Map.of("accountId",other.id(),"role","ADMIN","state","SUSPENDED")),true).statusCode());
        assertEquals(404,other.browser().get(root+"/moderation/reports?page=true").statusCode());
        assertEquals(404,other.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Suspended session","Must not persist"),true).statusCode());
        assertEquals(200,other.browser().get("/api/account").statusCode());
        assertEquals(409,admin.browser().jsonMethod("PUT",root+"/members",json.writeValueAsString(Map.of("accountId",admin.id(),"role","ADMIN","state","SUSPENDED")),true).statusCode());
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",json.writeValueAsString(Map.of("accountId",other.id(),"role","ADMIN","state","ACTIVE")),true).statusCode());
        assertEquals(200,other.browser().get(root+"/moderation/reports?page=true").statusCode());
    }

    @Test void hideAndResolutionRollBackTogetherWhenFinalAuditFails() throws Exception {
        var author=communityAccount("Atomic hide author");var reporter=communityAccount("Atomic hide reporter");var mod=communityAccount("Atomic hide moderator");
        UUID c=community();join(c,author,"MEMBER");join(c,reporter,"MEMBER");join(c,mod,"MODERATOR");
        UUID report=moderationReport(c,author,reporter,false);
        try(var connection=admin()) {
            execute(connection,"create function replica.fixture_reject_resolution() returns trigger language plpgsql as $$ begin if NEW.report_id='"+report+"'::uuid and NEW.action='RESOLVE_REPORT' then raise exception using errcode='22023',message='fixture_reject'; end if; return NEW; end $$");
            execute(connection,"create trigger fixture_reject_resolution before insert on replica.community_moderation_event for each row execute function replica.fixture_reject_resolution()");
            try {
                assertEquals("22023",finishReport(c,mod.id(),report,"RESOLVED","Atomic hide review",true));
                assertEquals("OPEN",scalar(connection,"select status from replica.community_report where id=?",report));
                assertEquals("ACTIVE",scalar(connection,"select status from replica.community_post where id=(select post_id from replica.community_report where id=?)",report));
                assertEquals(0,count("select count(*) from replica.community_moderation_event where report_id=?",report));
            } finally {
                execute(connection,"drop trigger fixture_reject_resolution on replica.community_moderation_event");
                execute(connection,"drop function replica.fixture_reject_resolution()");
            }
        }
        assertEquals("OK",finishReport(c,mod.id(),report,"RESOLVED","Atomic hide review",true));
        assertEquals(2,count("select count(*) from replica.community_moderation_event where report_id=?",report));
    }

    private UUID moderationReport(UUID community,CommunityAccount author,CommunityAccount reporter,boolean comment) throws Exception {
        var json=bean(tools.jackson.databind.ObjectMapper.class);String root="/api/communities/"+community;
        var post=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Moderation fixture","Reviewable content"),true);
        assertEquals(201,post.statusCode());String target=json.readTree(post.body()).get("id").asText();
        if(comment) {
            var reply=author.browser().jsonPost(root+"/posts/"+target+"/comments","{\"body\":\"Reviewable reply\"}",true);
            assertEquals(201,reply.statusCode());target=json.readTree(reply.body()).get("id").asText();
        }
        var report=reporter.browser().jsonPost(root+"/reports",json.writeValueAsString(Map.of("targetType",comment?"COMMENT":"POST","targetId",target,"reason","Review this content")),true);
        assertEquals(201,report.statusCode());return UUID.fromString(json.readTree(report.body()).asText());
    }
    private String finishReport(UUID community,UUID actor,UUID report,String decision,String note,boolean hide) throws Exception {
        try(var connection=login("fixture_runtime")) {
            if(hide)scalar(connection,"select replica.hide_reported_content(?,?,?,?)",actor,community,report,note);
            else scalar(connection,"select replica.resolve_community_report(?,?,?,?,?)",actor,community,report,decision,note);
            return "OK";
        }catch(SQLException failure){return failure.getSQLState();}
    }

    @Test void lostSessionRejectsMutationsBeforeAuthenticationAndProfileDetectsExpiry() throws Exception {
        var account=communityAccount("Expired session account");
        UUID pilot=community();join(pilot,account,"MEMBER");
        var browser=account.browser();
        assertEquals(204,browser.post("/api/auth/logout","",true).statusCode());
        // Keep the stale CSRF token, as JavaFX does after a server restart/expiry.
        assertEquals(403,browser.jsonPost("/api/communities/"+pilot+"/posts",
                postPayload(UUID.randomUUID(),"Stale session","Never saved"),true).statusCode());
        assertEquals(401,browser.get("/api/account").statusCode());
        assertEquals(0,count("select count(*) from replica.community_post where community_id=?",pilot));
    }

    @Test void administrationScopesRolesVersionsMembershipAndLocalAcademicLink() throws Exception {
        var admin=communityAccount("Community admin");var member=communityAccount("Ordinary member");var other=communityAccount("Other admin");
        UUID pilot=community(),foreign=community();join(pilot,admin,"ADMIN");join(pilot,member,"MEMBER");join(foreign,other,"ADMIN");
        var json=bean(tools.jackson.databind.ObjectMapper.class);String root="/api/communities/"+pilot;
        assertEquals(401,new Browser().get(root+"/administration").statusCode());
        assertEquals(404,member.browser().get(root+"/administration").statusCode());assertEquals(404,other.browser().get(root+"/administration").statusCode());
        var snapshot=admin.browser().get(root+"/administration");assertEquals(200,snapshot.statusCode());
        assertFalse(snapshot.body().contains(admin.login()));assertFalse(snapshot.body().contains("password"));
        var f=fixture();long enrollment=count("select count(*) from replica.enrollment"),members=count("select count(*) from replica.community_membership");
        String settings=json.writeValueAsString(Map.of("name","Renamed pilot","description","Independent group","rules","Respect members",
                "version",0,"offeringId",f.offering));
        assertEquals(403,admin.browser().jsonMethod("PUT",root,settings,false).statusCode());
        assertEquals(204,admin.browser().jsonMethod("PUT",root,settings,true).statusCode());
        assertEquals(409,admin.browser().jsonMethod("PUT",root,settings,true).statusCode());
        var context=json.readTree(member.browser().get(root+"/context").body());assertEquals(f.offering.toString(),context.get("offeringId").asText());
        assertEquals(enrollment,count("select count(*) from replica.enrollment"));assertEquals(members,count("select count(*) from replica.community_membership"));
        String self=json.writeValueAsString(Map.of("accountId",member.id(),"role","ADMIN","state","ACTIVE"));
        assertEquals(404,member.browser().jsonMethod("PUT",root+"/members",self,true).statusCode());
        String retire=json.writeValueAsString(Map.of("accountId",member.id(),"role","MEMBER","state","REMOVED"));
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",retire,true).statusCode());
        assertEquals(404,member.browser().get(root+"/posts").statusCode());
        assertEquals(200,member.browser().get("/api/account").statusCode(),"Session remains valid, community permission does not");
        String restore=json.writeValueAsString(Map.of("accountId",member.id(),"role","MEMBER","state","ACTIVE"));
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",restore,true).statusCode());
        assertEquals(200,member.browser().get(root+"/posts").statusCode());
        String suspend=json.writeValueAsString(Map.of("accountId",member.id(),"role","MEMBER","state","SUSPENDED"));
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",suspend,true).statusCode());
        assertEquals(404,member.browser().get(root+"/posts").statusCode());
        assertEquals(409,admin.browser().jsonMethod("PUT",root+"/members",json.writeValueAsString(Map.of("accountId",admin.id(),"role","MEMBER","state","ACTIVE")),true).statusCode());
        // Admission by login does not expose the login in the member projection.
        var admitted=communityAccount("Invited member");
        assertEquals(204,admin.browser().jsonMethod("PUT",root+"/members",json.writeValueAsString(Map.of("login",admitted.login(),"role","MEMBER","state","ACTIVE")),true).statusCode());
        assertFalse(admin.browser().get(root+"/administration").body().contains(admitted.login()));
    }

    @Test void tagsAreScopedRetirableAndFilteredBeforeCursorPagination() throws Exception {
        var admin=communityAccount("Tag admin");var author=communityAccount("Tagged author");UUID a=community(),b=community();
        join(a,admin,"ADMIN");join(b,admin,"ADMIN");join(a,author,"MEMBER");
        var json=bean(tools.jackson.databind.ObjectMapper.class);String root="/api/communities/"+a;
        var created=admin.browser().jsonMethod("PUT",root+"/tags","{\"name\":\"Calculo\",\"active\":true}",true);
        assertEquals(200,created.statusCode());String tag=json.readTree(created.body()).asText();
        assertEquals(409,admin.browser().jsonMethod("PUT",root+"/tags","{\"name\":\"calculo\",\"active\":true}",true).statusCode());
        assertEquals(404,author.browser().jsonMethod("PUT",root+"/tags","{\"name\":\"Forbidden\",\"active\":true}",true).statusCode());
        var foreign=admin.browser().jsonMethod("PUT","/api/communities/"+b+"/tags","{\"name\":\"Other\",\"active\":true}",true);
        String foreignId=json.readTree(foreign.body()).asText();String first=null;
        for(int i=0;i<3;i++) {
            var payload=new HashMap<String,Object>();payload.put("requestKey",UUID.randomUUID());payload.put("title","Tagged question "+i);payload.put("body","Body");payload.put("tagIds",List.of(tag));
            var result=author.browser().jsonPost(root+"/posts",json.writeValueAsString(payload),true);assertEquals(201,result.statusCode());first=json.readTree(result.body()).get("id").asText();
        }
        assertEquals(201,author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Untagged question","Excluded"),true).statusCode());
        var page=json.readTree(author.browser().get(root+"/posts?limit=2&tagId="+tag).body());assertEquals(2,page.get("posts").size());
        String cursor="&beforeTime="+java.net.URLEncoder.encode(page.get("nextBeforeTime").asText(),java.nio.charset.StandardCharsets.UTF_8)+"&beforeId="+page.get("nextBeforeId").asText();
        var next=json.readTree(author.browser().get(root+"/posts?limit=2&tagId="+tag+cursor).body());assertEquals(1,next.get("posts").size());
        assertEquals(404,author.browser().get(root+"/posts?tagId="+foreignId).statusCode());
        assertEquals(400,author.browser().jsonMethod("PUT",root+"/posts/"+first+"/tags","{\"tagIds\":[\""+foreignId+"\"]}",true).statusCode());
        assertEquals(404,admin.browser().jsonMethod("PUT",root+"/posts/"+first+"/tags","{\"tagIds\":[]}",true).statusCode());
        assertEquals(204,author.browser().jsonMethod("PUT",root+"/posts/"+first+"/tags","{\"tagIds\":[]}",true).statusCode());
        assertEquals(200,admin.browser().jsonMethod("PUT",root+"/tags","{\"id\":\""+tag+"\",\"name\":\"Calculo\",\"active\":false}",true).statusCode());
        assertTrue(json.readTree(author.browser().get(root+"/tags").body()).isEmpty());
        assertEquals(404,author.browser().get(root+"/posts?tagId="+tag).statusCode());
        assertEquals(2,count("select count(*) from replica.community_post_tag where tag_id=?",UUID.fromString(tag)));
    }

    @Test void taggedCreationIsAtomicAndItsRetryCannotChangeTagIntent() throws Exception {
        var admin=communityAccount("Atomic tag admin");var writer=communityAccount("Atomic tag writer");UUID pilot=community();
        join(pilot,admin,"ADMIN");join(pilot,writer,"MEMBER");String root="/api/communities/"+pilot;
        var json=bean(tools.jackson.databind.ObjectMapper.class);
        String tag=json.readTree(admin.browser().jsonMethod("PUT",root+"/tags","{\"name\":\"Programacion\",\"active\":true}",true).body()).asText();
        UUID key=UUID.randomUUID();
        var payload=new HashMap<String,Object>();payload.put("requestKey",key);payload.put("title","Atomic creation");payload.put("body","Body");payload.put("tagIds",List.of(UUID.randomUUID()));
        assertEquals(400,writer.browser().jsonPost(root+"/posts",json.writeValueAsString(payload),true).statusCode());
        assertEquals(0,count("select count(*) from replica.community_post where community_id=?",pilot));
        payload.put("tagIds",List.of(tag));String body=json.writeValueAsString(payload);
        var outcomes=simultaneous(()->writer.browser().jsonPost(root+"/posts",body,true),()->writer.browser().jsonPost(root+"/posts",body,true));
        assertEquals(201,outcomes.getFirst().statusCode());assertEquals(201,outcomes.getLast().statusCode());
        assertEquals(1,count("select count(*) from replica.community_post where community_id=?",pilot));
        payload.put("tagIds",List.of());
        assertEquals(409,writer.browser().jsonPost(root+"/posts",json.writeValueAsString(payload),true).statusCode());
        String id=json.readTree(outcomes.getFirst().body()).get("id").asText();
        assertEquals(204,admin.browser().jsonPost(root+"/moderation/hide",json.writeValueAsString(Map.of(
                "targetType","POST","targetId",id,"reason","Hide replay target")),true).statusCode());
        assertEquals(404,writer.browser().jsonPost(root+"/posts",body,true).statusCode(),"Replay must not return hidden text");
    }

    @Test void concurrentAdminDemotionsCannotRemoveTheLastAdministrator() throws Exception {
        var first=communityAccount("First administrator");var second=communityAccount("Second administrator");UUID pilot=community();
        join(pilot,first,"ADMIN");join(pilot,second,"ADMIN");
        var outcomes=simultaneous(()->demote(pilot,first.id()),()->demote(pilot,second.id()));
        assertEquals(Set.of("OK","P1409"),new HashSet<>(outcomes));
        assertEquals(1,count("select count(*) from replica.community_membership where community_id=? and active and role='ADMIN'",pilot));
    }
    private String demote(UUID community,UUID actor) throws Exception {
        try(var c=login("fixture_runtime")) {
            scalar(c,"select replica.set_community_member(?,?,?,null,'MEMBER','ACTIVE')",actor,community,actor);return "OK";
        } catch(SQLException failure){return failure.getSQLState();}
    }

    @Test void votesAreIdempotentConcurrentPrivateAndRespectVisibilityAndMembership() throws Exception {
        var author=communityAccount("Vote author");var voter=communityAccount("Voter");var second=communityAccount("Second voter");var outsider=communityAccount("Outside voter");
        UUID c=community();join(c,author,"ADMIN");join(c,voter,"MEMBER");join(c,second,"MEMBER");
        var json=bean(tools.jackson.databind.ObjectMapper.class);String root="/api/communities/"+c;
        var created=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Useful question","Body"),true);
        UUID id=UUID.fromString(json.readTree(created.body()).get("id").asText());String path=root+"/posts/"+id+"/vote";
        assertEquals(403,voter.browser().jsonMethod("PUT",path,"{\"value\":1}",false).statusCode());
        assertEquals(404,author.browser().jsonMethod("PUT",path,"{\"value\":1}",true).statusCode());
        assertEquals(404,outsider.browser().jsonMethod("PUT",path,"{\"value\":1}",true).statusCode());
        var replies=simultaneous(()->voter.browser().jsonMethod("PUT",path,"{\"value\":1}",true),()->voter.browser().jsonMethod("PUT",path,"{\"value\":1}",true));
        for(var reply:replies)assertEquals(200,reply.statusCode());
        assertEquals(1,count("select count(*) from replica.post_vote where post_id=?",id));
        var opposite=simultaneous(()->voter.browser().jsonMethod("PUT",path,"{\"value\":1}",true),()->voter.browser().jsonMethod("PUT",path,"{\"value\":-1}",true));
        for(var reply:opposite)assertEquals(200,reply.statusCode());
        assertEquals(1,count("select count(*) from replica.post_vote where post_id=?",id));
        var changed=json.readTree(voter.browser().jsonMethod("PUT",path,"{\"value\":-1}",true).body());assertEquals(-1,changed.get("score").asInt());assertEquals(-1,changed.get("myVote").asInt());
        assertEquals(200,second.browser().jsonMethod("PUT",path,"{\"value\":1}",true).statusCode());
        var removed=json.readTree(voter.browser().jsonMethod("DELETE",path,null,true).body());assertEquals(1,removed.get("score").asInt());assertEquals(0,removed.get("myVote").asInt());
        assertEquals(200,voter.browser().jsonMethod("DELETE",path,null,true).statusCode());
        assertEquals(400,voter.browser().jsonMethod("PUT",path,"{\"value\":0}",true).statusCode());
        assertEquals(400,voter.browser().jsonMethod("PUT",path,"{\"value\":2}",true).statusCode());
        try(var db=admin()){execute(db,"update replica.community_membership set state='SUSPENDED' where community_id=? and account_id=?",c,second.id());}
        assertEquals(404,second.browser().jsonMethod("DELETE",path,null,true).statusCode());
        assertEquals(1,count("select count(*) from replica.post_vote where post_id=?",id));
        var page=json.readTree(author.browser().get(root+"/posts").body()).get("posts").get(0);assertEquals(1,page.get("score").asInt());assertEquals(0,page.get("myVote").asInt());
        assertFalse(page.toString().contains(second.login()));assertFalse(page.toString().contains(second.id().toString()));
        assertEquals(204,author.browser().jsonPost(root+"/moderation/hide",json.writeValueAsString(Map.of("targetType","POST","targetId",id,"reason","Hide vote test")),true).statusCode());
        assertEquals(404,voter.browser().jsonMethod("PUT",path,"{\"value\":1}",true).statusCode());
        assertEquals(404,voter.browser().jsonMethod("DELETE",path,null,true).statusCode());
        assertTrue(json.readTree(author.browser().get(root+"/posts?query=Useful").body()).get("posts").isEmpty());
        try(var db=login("fixture_runtime")){assertEquals("42501",assertThrows(SQLException.class,()->scalar(db,"select count(*) from replica.post_vote")).getSQLState());}
    }

    @Test void literalSearchRankingAndScoreCursorAreScopedAndCombinedWithTags() throws Exception {
        var author=communityAccount("Search author");var voter=communityAccount("Search voter");UUID c=community();join(c,author,"ADMIN");join(c,voter,"MEMBER");
        var json=bean(tools.jackson.databind.ObjectMapper.class);String root="/api/communities/"+c;
        String tag=json.readTree(author.browser().jsonMethod("PUT",root+"/tags","{\"name\":\"Search\",\"active\":true}",true).body()).asText();
        String id=null;
        for(int i=0;i<3;i++){
            var payload=Map.of("requestKey",UUID.randomUUID(),"title","LITERAL %_ question "+i,"body","Search body","tagIds",List.of(tag));
            var response=author.browser().jsonPost(root+"/posts",json.writeValueAsString(payload),true);assertEquals(201,response.statusCode());id=json.readTree(response.body()).get("id").asText();
        }
        assertEquals(201,author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Literal other","Not the percent underscore"),true).statusCode());
        assertEquals(200,voter.browser().jsonMethod("PUT",root+"/posts/"+id+"/vote","{\"value\":1}",true).statusCode());
        var search=json.readTree(voter.browser().get(root+"/posts?query=%25_&tagId="+tag+"&order=score&limit=2").body());assertEquals(2,search.get("posts").size());
        assertEquals(id,search.get("posts").get(0).get("id").asText());assertEquals(1,search.get("posts").get(0).get("myVote").asInt());
        String cursor="&beforeScore="+search.get("nextBeforeScore").asLong()+"&beforeTime="+java.net.URLEncoder.encode(search.get("nextBeforeTime").asText(),java.nio.charset.StandardCharsets.UTF_8)+"&beforeId="+search.get("nextBeforeId").asText();
        var next=json.readTree(voter.browser().get(root+"/posts?query=%25_&tagId="+tag+"&order=score&limit=2"+cursor).body());assertEquals(1,next.get("posts").size());
        assertEquals(4,json.readTree(voter.browser().get(root+"/posts?query=literal").body()).get("posts").size());
        assertEquals(4,json.readTree(voter.browser().get(root+"/posts?query=%20%20").body()).get("posts").size());
        assertEquals(400,voter.browser().get(root+"/posts?query="+"x".repeat(201)).statusCode());
        assertEquals(400,voter.browser().get(root+"/posts?order=unknown").statusCode());
        assertEquals(400,voter.browser().get(root+"/posts?order=score&beforeId="+id+"&beforeTime=2026-01-01T00:00:00Z").statusCode());
        assertEquals(204,author.browser().jsonMethod("DELETE",root+"/posts/"+id,null,true).statusCode());
        assertEquals(404,voter.browser().jsonMethod("PUT",root+"/posts/"+id+"/vote","{\"value\":-1}",true).statusCode());
        assertEquals(2,json.readTree(voter.browser().get(root+"/posts?query=%25_").body()).get("posts").size());
    }

    @Test void editableProfilesAreVersionedPrivateAndCannotAssignIdentity() throws Exception {
        var first=communityAccount("Profile owner");var peer=communityAccount("Profile peer");var outside=communityAccount("Outside profile");UUID c=community();join(c,first,"MEMBER");join(c,peer,"MEMBER");
        var json=bean(tools.jackson.databind.ObjectMapper.class);String own="/api/account/profile",publicPath="/api/profiles/"+first.id();
        assertEquals(401,new Browser().get(own).statusCode());assertEquals(404,outside.browser().get(publicPath).statusCode());
        var before=json.readTree(first.browser().get(own).body());assertEquals(0,before.get("version").asLong());
        var payload=new HashMap<String,Object>();payload.put("alias","Updated alias");payload.put("description","Brief profile");payload.put("declaredUniversity","Declared campus");payload.put("declaredCareer","Systems");payload.put("version",0);
        payload.put("accountId",peer.id());payload.put("studentId",upgradedStudent);payload.put("institutionalIdentityVerified",true);payload.put("role","ADMIN");String body=json.writeValueAsString(payload);
        assertEquals(403,first.browser().jsonMethod("PUT",own,body,false).statusCode());
        var replies=simultaneous(()->first.browser().jsonMethod("PUT",own,body,true),()->first.browser().jsonMethod("PUT",own,body,true));
        assertEquals(Set.of(200,409),new HashSet<>(replies.stream().map(r->r.statusCode()).toList()));
        var profile=json.readTree(peer.browser().get(publicPath).body());assertEquals(7,profile.size());assertFalse(profile.get("institutionalIdentityVerified").asBoolean());assertEquals("Updated alias",profile.get("alias").asText());
        assertFalse(profile.toString().contains(first.login()));assertFalse(profile.has("version"));assertFalse(profile.has("studentId"));assertFalse(profile.has("password"));
        assertEquals("Profile peer",json.readTree(peer.browser().get(own).body()).get("alias").asText());
        assertEquals("Updated alias",json.readTree(first.browser().get("/api/account").body()).get("alias").asText());
        payload.put("version",1);payload.put("description","x".repeat(301));assertEquals(400,first.browser().jsonMethod("PUT",own,json.writeValueAsString(payload),true).statusCode());
        payload.put("description","");payload.put("alias","x");assertEquals(400,first.browser().jsonMethod("PUT",own,json.writeValueAsString(payload),true).statusCode());
        assertEquals(1,json.readTree(first.browser().get(own).body()).get("version").asLong());
        try(var db=admin()){execute(db,"update replica.community_membership set state='SUSPENDED' where community_id=? and account_id=?",c,peer.id());}
        assertEquals(404,peer.browser().get(publicPath).statusCode());
    }

    @Test void activityIsFilteredBeforePaginationAndExcludesHiddenDeletedAndForeignContent() throws Exception {
        var author=communityAccount("Activity author");var viewer=communityAccount("Activity viewer");UUID common=community(),privateGroup=community();
        join(common,author,"ADMIN");join(privateGroup,author,"ADMIN");join(common,viewer,"MEMBER");var json=bean(tools.jackson.databind.ObjectMapper.class);
        String root="/api/communities/"+common;String first=null;
        for(int i=0;i<3;i++){var r=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Visible activity "+i,"Visible body"),true);assertEquals(201,r.statusCode());first=json.readTree(r.body()).get("id").asText();}
        assertEquals(201,author.browser().jsonPost(root+"/posts/"+first+"/comments","{\"body\":\"Visible comment\"}",true).statusCode());
        for(int i=0;i<4;i++)assertEquals(201,author.browser().jsonPost("/api/communities/"+privateGroup+"/posts",postPayload(UUID.randomUUID(),"Private activity","Secret"),true).statusCode());
        var hidden=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Hidden activity","Hidden text"),true);String hiddenId=json.readTree(hidden.body()).get("id").asText();
        assertEquals(201,author.browser().jsonPost(root+"/posts/"+hiddenId+"/comments","{\"body\":\"Hidden parent comment\"}",true).statusCode());
        assertEquals(204,author.browser().jsonPost(root+"/moderation/hide",json.writeValueAsString(Map.of("targetType","POST","targetId",hiddenId,"reason","Hide activity")),true).statusCode());
        var deleted=author.browser().jsonPost(root+"/posts",postPayload(UUID.randomUUID(),"Deleted activity","Deleted text"),true);String deletedId=json.readTree(deleted.body()).get("id").asText();
        assertEquals(204,author.browser().jsonMethod("DELETE",root+"/posts/"+deletedId,null,true).statusCode());
        String path="/api/profiles/"+author.id()+"/activity";
        var page=json.readTree(viewer.browser().get(path+"?limit=2").body());assertEquals(2,page.get("items").size());
        String cursor="?limit=2&beforeTime="+java.net.URLEncoder.encode(page.get("nextBeforeTime").asText(),java.nio.charset.StandardCharsets.UTF_8)+"&beforeId="+page.get("nextBeforeId").asText();
        var next=json.readTree(viewer.browser().get(path+cursor).body());assertEquals(2,next.get("items").size());assertTrue(next.get("nextBeforeId").isNull());
        String combined=page.toString()+next;assertFalse(combined.contains("Private"));assertFalse(combined.contains("Hidden"));assertFalse(combined.contains("Deleted"));assertTrue(combined.contains("COMMENT"));
        assertEquals(400,viewer.browser().get(path+"?limit=51").statusCode());
        try(var db=admin()){execute(db,"update replica.community_membership set state='REMOVED' where community_id=? and account_id=?",common,viewer.id());}
        assertEquals(404,viewer.browser().get(path).statusCode());
    }

    @Test void runtimeCannotWriteOrInvokeAcademicFunctions() throws Exception {
        var f=fixture();
        try(var c=login("fixture_runtime")) {
            c.setAutoCommit(false); context(c,f.university,f.student);
            assertEquals("42501",assertThrows(SQLException.class,()->scalar(c,"select replica.open_enrollment(?)",f.offering)).getSQLState());c.rollback();
            context(c,f.university,f.student);
            assertEquals("42501",assertThrows(SQLException.class,()->execute(c,"update replica.wallet set balance=999 where student_id=?",f.student)).getSQLState());c.rollback();
        }
        assertEquals(100,count("select balance from replica.wallet where student_id=?",f.student));
    }
}
