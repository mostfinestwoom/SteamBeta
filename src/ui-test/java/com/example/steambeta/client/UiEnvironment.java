package com.example.steambeta.client;

import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Suite-owned native PostgreSQL cluster and executable backend, never local application scripts. */
final class UiEnvironment implements AutoCloseable {
    final Path root=Path.of("").toAbsolutePath();
    final Path work;
    final Path pg=Path.of(System.getProperty("ui.postgres.bin","C:/Program Files/PostgreSQL/18/bin"));
    final String secret=UUID.randomUUID().toString();
    final String database="replica_test_ui_"+UUID.randomUUID().toString().replace("-","");
    final int dbPort=port(),httpPort=differentPort(dbPort);
    Process backend;
    boolean clusterOwned;
    String url(){return "http://127.0.0.1:"+httpPort;}
    String jdbc(){return "jdbc:postgresql://127.0.0.1:"+dbPort+"/"+database;}
    private static int port(){try(var socket=new java.net.ServerSocket(0,0,InetAddress.getLoopbackAddress())){int value=socket.getLocalPort();return value==8080?port():value;}catch(Exception e){throw new IllegalStateException(e);}}
    private static int differentPort(int other){int value=port();return value==other?differentPort(other):value;}
    UiEnvironment() throws Exception {
        work=Files.createDirectories(root.resolve("target/ui-work/"+UUID.randomUUID()));
        Runtime.getRuntime().addShutdownHook(new Thread(()->{try{close();}catch(Exception ignored){}},"ui-owned-cleanup"));
        try {
            if(!Files.isExecutable(pg.resolve("initdb.exe")))throw new IllegalStateException("Native PostgreSQL required; set -Dui.postgres.bin");
            var passwordFile=work.resolve("init-password");Files.writeString(passwordFile,secret);
            run(List.of(pg.resolve("initdb.exe").toString(),"-D",work.resolve("data").toString(),"-U","fixture_admin","--auth=scram-sha-256","--pwfile="+passwordFile,"--encoding=UTF8","--locale-provider=builtin","--builtin-locale=C.UTF-8"),Map.of(),60);
            Files.delete(passwordFile);
            clusterOwned=true;
            run(List.of(pg.resolve("pg_ctl.exe").toString(),"-D",work.resolve("data").toString(),"-l",work.resolve("postgres.log").toString(),"-o","-h 127.0.0.1 -p "+dbPort,"-w","start"),Map.of(),30);
            try(var c=DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"+dbPort+"/postgres","fixture_admin",secret);var s=c.createStatement()){
                s.execute("create database "+database);
                s.execute("create role replica_app nologin nosuperuser nobypassrls");s.execute("create role replica_academic nologin nosuperuser nobypassrls");
                s.execute("create role fixture_runtime login nosuperuser nobypassrls password '"+secret+"' in role replica_app");
                s.execute("create role fixture_migrator login nosuperuser nobypassrls password '"+secret+"'");
                s.execute("grant create on database "+database+" to fixture_migrator");
            }
            // Build existing backend without running its unrelated IT suite or installing artifacts.
            run(List.of("cmd.exe","/c",".\\mvnw.cmd","-B","-f","backend/pom.xml","-DskipTests","package"),Map.of(),180);
            var migration=environment();migration.put("REPLICA_MIGRATION_USER","fixture_migrator");migration.put("REPLICA_MIGRATION_PASSWORD",secret);
            run(List.of(java(),"-jar",jar(),"--spring.profiles.active=migration"),migration,60);
            startBackend();
        }catch(Exception failure){close();throw failure;}
    }
    private String java(){return Path.of(System.getProperty("java.home"),"bin/java.exe").toString();}
    private String jar(){return root.resolve("backend/target/backend-1.0-SNAPSHOT.jar").toString();}
    private Map<String,String> environment(){var values=new HashMap<String,String>();values.put("REPLICA_DB_URL",jdbc());values.put("REPLICA_DB_USER","fixture_runtime");values.put("REPLICA_DB_PASSWORD",secret);values.put("REPLICA_HTTP_PORT",Integer.toString(httpPort));values.put("REPLICA_HTTP_ADDRESS","127.0.0.1");return values;}
    private Process process(List<String> command,Map<String,String> variables)throws Exception {
        return process(command,variables,false);
    }
    private Process process(List<String> command,Map<String,String> variables,boolean captureStartup)throws Exception {
        var builder=new ProcessBuilder(command).directory(root.toFile()).redirectOutput(captureStartup?ProcessBuilder.Redirect.PIPE:ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().keySet().removeIf(k->k.startsWith("REPLICA_")||k.startsWith("SPRING_")||k.equals("PGPASSWORD"));
        builder.environment().putAll(variables);return builder.start();
    }
    private void run(List<String> command,Map<String,String> variables,int seconds)throws Exception {
        Process child=process(command,variables);
        try{if(!child.waitFor(seconds,TimeUnit.SECONDS))throw new IllegalStateException("Owned fixture command timed out");if(child.exitValue()!=0)throw new IllegalStateException("Owned fixture command failed: "+Path.of(command.getFirst()).getFileName());}
        finally{if(child.isAlive()){child.descendants().forEach(ProcessHandle::destroyForcibly);child.destroyForcibly();child.waitFor(10,TimeUnit.SECONDS);}}
    }
    void startBackend()throws Exception {
        // Refuse unknown listeners instead of reusing a server on an occupied port.
        try(var reservation=new java.net.ServerSocket()){reservation.bind(new InetSocketAddress("127.0.0.1",httpPort));}
        backend=process(List.of(java(),"-jar",jar(),"--spring.profiles.active=local"),environment(),true);
        var ownedStartup=new java.util.concurrent.atomic.AtomicBoolean();final Process owned=backend;
        var reader=new Thread(()->{try(var lines=new java.io.BufferedReader(new java.io.InputStreamReader(owned.getInputStream()))){String line;while((line=lines.readLine())!=null)if(line.contains("Tomcat started on port "+httpPort+" "))ownedStartup.set(true);}catch(java.io.IOException ignored){}},"ui-backend-startup");reader.setDaemon(true);reader.start();
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();long until=System.nanoTime()+Duration.ofSeconds(45).toNanos();
        while(System.nanoTime()<until){
            if(!backend.isAlive())throw new IllegalStateException("Owned backend exited before HTTP readiness");
            if(!ownedStartup.get()){TimeUnit.MILLISECONDS.sleep(100);continue;}
            try{var response=http.send(HttpRequest.newBuilder(URI.create(url()+"/api/account")).timeout(Duration.ofSeconds(1)).GET().build(),HttpResponse.BodyHandlers.discarding());
                if(response.statusCode()==401){var csrf=http.send(HttpRequest.newBuilder(URI.create(url()+"/api/auth/csrf")).timeout(Duration.ofSeconds(1)).GET().build(),HttpResponse.BodyHandlers.ofString());if(csrf.statusCode()==200&&csrf.body().contains("headerName"))return;}
            }catch(java.io.IOException ignored){}
            TimeUnit.MILLISECONDS.sleep(100);
        }
        throw new IllegalStateException("Expected HTTP readiness not reached");
    }
    void stopBackend()throws Exception {if(backend!=null){backend.destroy();if(!backend.waitFor(15,TimeUnit.SECONDS)){backend.destroyForcibly();backend.waitFor(10,TimeUnit.SECONDS);}if(backend.isAlive())throw new IllegalStateException("Owned backend still active");backend=null;}}
    void sql(String query,Object...args)throws Exception {try(var c=DriverManager.getConnection(jdbc(),"fixture_admin",secret);var s=c.prepareStatement(query)){for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);s.execute();}}
    record User(String login,String password,String alias,String id){@Override public String toString(){return "Synthetic user: "+alias;}}
    User user(String alias)throws Exception {String login="ui."+UUID.randomUUID(),password=UUID.randomUUID().toString();var api=new ApiClient(url());try{api.register(login,password,alias,"","");api.login(login,password);return new User(login,password,alias,api.profile().accountId());}finally{api.logout();}}
    UUID community(String title)throws Exception{UUID id=UUID.randomUUID();sql("insert into replica.community(id,slug,name,description,rules) values(?,?,?,'Synthetic UI fixture','Test rules')",id,"ui-"+id,title);return id;}
    void join(UUID community,User user,String role)throws Exception{sql("insert into replica.community_membership(community_id,account_id,role) values(?,?,?)",community,UUID.fromString(user.id()),role);}
    ApiClient as(User user)throws Exception{var api=new ApiClient(url());api.login(user.login(),user.password());return api;}
    @Override public synchronized void close()throws Exception {
        try{stopBackend();}finally{if(clusterOwned&&Files.exists(work.resolve("data/postmaster.pid"))){run(List.of(pg.resolve("pg_ctl.exe").toString(),"-D",work.resolve("data").toString(),"-m","immediate","-w","stop"),Map.of(),30);}clusterOwned=false;}
        Path data=work.resolve("data").normalize();
        if(!data.startsWith(root.resolve("target/ui-work").normalize())||!data.getParent().equals(work))throw new IllegalStateException("Unsafe fixture cleanup target");
        if(Files.exists(data)){try(var paths=Files.walk(data)){for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(path);}}
        Files.deleteIfExists(work.resolve("init-password"));
        Files.writeString(work.resolve("cleanup.txt"),"Owned backend stopped; disposable PostgreSQL stopped; data directory removed.\n");
    }
}
