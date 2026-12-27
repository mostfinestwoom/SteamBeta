package com.example.steambeta.client;

import com.google.gson.Gson;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** One instance, cookie store and CSRF token per login attempt/session. No disk persistence. */
public final class ApiClient {
    public record Identity(String studentId,String alias,String universityName) {}
    public record Profile(String accountId,String alias,String declaredUniversity,String declaredCareer,boolean institutionalIdentityVerified) {}
    public record PublicProfile(String accountId,String alias,String description,String declaredUniversity,String declaredCareer,boolean institutionalIdentityVerified,Long version,String avatar){}
    public record ProfileActivity(String id,String kind,String communityId,String postId,String title,String body,String createdAt){}
    public record ActivityPage(List<ProfileActivity> items,String nextBeforeTime,String nextBeforeId){}
    public record Subject(String offeringId,String code,String name,String termCode,String sectionCode,
                          long requiredCount,long completedCount,BigDecimal progressPercent) {}
    public record Activity(String activityId,String code,String name,boolean required,boolean completed) {}
    public record Detail(Subject summary,List<Activity> activities) {}
    public record Community(String id,String slug,String name,String description,String rules,String role) {}
    public record OpenCommunity(String id,String name,String description,String rules,long members) {}
    public record Tag(String id,String name,boolean active) { @Override public String toString(){return name;} }
    public record Member(String accountId,String alias,String role,String state) {}
    public record Settings(String id,String name,String description,String rules,long version,boolean open) {}
    public record Administration(Settings community,List<Member> members,List<Tag> tags,String offeringId) {}
    /** Energía: votos útiles netos recibidos en esta comunidad. El nivel (I a V) se deriva de ella. */
    public record Employee(int place,String accountId,String alias,String avatar,long energy) {
        static final long[] LEVELS={0,3,10,25,50};
        public int level() { int level=1;while(level<LEVELS.length&&energy>=LEVELS[level])level++;return level; }
    }
    public record DailyReport(long produced,long quota,long staff,List<Employee> ranking) {}
    public record AcademicContext(String subjectId,String subjectName,String offeringId,String termCode,String sectionCode) {}
    public record Post(String id,String communityId,String authorAccountId,String authorAlias,
                       String title,String body,String createdAt,String status,long commentCount,long score,int myVote,String authorAvatar) {}
    public record PostPage(List<Post> posts,String nextBeforeTime,String nextBeforeId,Long nextBeforeScore) {}
    public record VoteResult(long score,int myVote) {}
    public record Comment(String id,String postId,String authorAccountId,String authorAlias,String body,String status,String createdAt,String updatedAt,String authorAvatar) {}
    public record Report(String id,String postId,String commentId,String reason,String reporterAlias,String createdAt,String contentAuthorAlias,String content,String contentStatus,String status) {}
    public record ReportPage(List<Report> items,boolean hasMore,String nextTime,String nextId) {}
    private record Csrf(String headerName,String token) {}
    public static final class Failure extends RuntimeException {
        private final int status;
        private final String code;
        public Failure(int status) { this(status,null); }
        public Failure(int status,String code) { super("HTTP request failed"); this.status=status;this.code=code; }
        public int status() { return status; }
        public String code(){return code;}
    }
    private final URI base;
    private final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    private final HttpClient http=HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(4)).build();
    private final Gson json=new Gson();
    private Csrf csrf;
    private String accountId;
    public ApiClient() {
        this(System.getProperty("replica.api.url",System.getenv().getOrDefault("REPLICA_API_URL","http://localhost:8080")));
    }
    public ApiClient(String url) {
        base=URI.create(url.replaceAll("/+$","")+"/");
        if(!Set.of("http","https").contains(base.getScheme()) || base.getHost()==null || base.getUserInfo()!=null)
            throw new IllegalArgumentException("Invalid backend URL");
    }
    private String request(String path,String body) throws Exception {
        return request(path, body, "application/x-www-form-urlencoded", body == null ? "GET" : "POST");
    }
    private String request(String path,String body,String contentType) throws Exception {
        return request(path, body, contentType, "POST");
    }
    private String request(String path,String body,String contentType,String method) throws Exception {
        long timeout=Long.parseLong(System.getenv().getOrDefault("REPLICA_HTTP_TIMEOUT_SECONDS","12"));
        var builder=HttpRequest.newBuilder(base.resolve(path.substring(1))).timeout(Duration.ofSeconds(timeout))
                .header("Accept","application/json");
        if(method.equals("GET")) builder.GET();
        else {
            if(csrf==null) throw new IllegalStateException("CSRF token required");
            builder.header(csrf.headerName(),csrf.token());
            if(body!=null) builder.header("Content-Type",contentType);
            builder.method(method, body==null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        }
        var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()<200 || response.statusCode()>=300) {
            String code=null;
            try {var error=json.fromJson(response.body(),com.google.gson.JsonObject.class);if(error.has("error"))code=error.get("error").getAsString();}catch(RuntimeException ignored){}
            throw new Failure(response.statusCode(),code);
        }
        return response.body();
    }
    public Identity login(String login,String password) throws Exception {
        csrf=json.fromJson(request("/api/auth/csrf",null),Csrf.class);
        var identity=json.fromJson(request("/api/auth/login","login="+encode(login)+"&password="+encode(password)),Identity.class);
        // Spring Security clears the old token on successful authentication.
        csrf=json.fromJson(request("/api/auth/csrf",null),Csrf.class);
        accountId=profile().accountId();
        return identity;
    }
    public void register(String login,String password,String alias,String university,String career) throws Exception {
        csrf=json.fromJson(request("/api/auth/csrf",null),Csrf.class);
        var data=new LinkedHashMap<String,String>();
        data.put("login",login);data.put("password",password);data.put("alias",alias);
        data.put("declaredUniversity",university);data.put("declaredCareer",career);
        request("/api/auth/register",json.toJson(data),"application/json");
    }
    public List<Community> communities() throws Exception {
        return List.of(json.fromJson(request("/api/me/communities",null),Community[].class));
    }
    public List<OpenCommunity> openCommunities() throws Exception {
        return List.of(json.fromJson(request("/api/communities",null),OpenCommunity[].class));
    }
    public Community createCommunity(String name,String description,String rules,boolean open) throws Exception {
        return json.fromJson(request("/api/communities",json.toJson(Map.of("name",name,"description",description,"rules",rules,"open",open)),"application/json"),Community.class);
    }
    public Community joinCommunity(String id) throws Exception {
        return json.fromJson(request("/api/communities/"+UUID.fromString(id)+"/membership",null,"application/json","PUT"),Community.class);
    }
    public void leaveCommunity(String id) throws Exception {
        request("/api/communities/"+UUID.fromString(id)+"/membership",null,"application/json","DELETE");
    }
    public DailyReport report(String id) throws Exception {
        return json.fromJson(request("/api/communities/"+UUID.fromString(id)+"/report",null),DailyReport.class);
    }
    public void changePassword(String current,String replacement) throws Exception {
        request("/api/account/password",json.toJson(Map.of("current",current,"replacement",replacement)),"application/json","PUT");
    }
    public void saveAvatar(String avatar) throws Exception {
        request("/api/account/avatar",json.toJson(Map.of("avatar",avatar)),"application/json","PUT");
    }
    public Profile profile() throws Exception { return json.fromJson(request("/api/account",null),Profile.class); }
    public PublicProfile publicProfile(String id)throws Exception{return json.fromJson(request("/api/profiles/"+UUID.fromString(id),null),PublicProfile.class);}
    public PublicProfile editableProfile()throws Exception{return json.fromJson(request("/api/account/profile",null),PublicProfile.class);}
    public void editProfile(String alias,String description,String university,String career,long version)throws Exception{
        request("/api/account/profile",json.toJson(Map.of("alias",alias,"description",description,"declaredUniversity",university==null?"":university,"declaredCareer",career==null?"":career,"version",version)),"application/json","PUT");
    }
    public ActivityPage activity(String id,String time,String beforeId)throws Exception{
        String path="/api/profiles/"+UUID.fromString(id)+"/activity?limit=10";
        if(time!=null)path+="&beforeTime="+encode(time)+"&beforeId="+UUID.fromString(beforeId);
        return json.fromJson(request(path,null),ActivityPage.class);
    }
    public PostPage posts(String communityId,String beforeTime,String beforeId) throws Exception {
        return posts(communityId,beforeTime,beforeId,null);
    }
    public PostPage posts(String communityId,String beforeTime,String beforeId,String tagId) throws Exception {
        return posts(communityId,beforeTime,beforeId,tagId,"","recent",null);
    }
    public PostPage posts(String communityId,String beforeTime,String beforeId,String tagId,String query,String order,Long beforeScore) throws Exception {
        String path="/api/communities/"+UUID.fromString(communityId)+"/posts?limit=10";
        if(tagId!=null)path+="&tagId="+UUID.fromString(tagId);
        path+="&query="+encode(query)+"&order="+encode(order);
        if(beforeScore!=null)path+="&beforeScore="+beforeScore;
        if(beforeTime!=null && beforeId!=null) {
            path+="&beforeTime="+encode(beforeTime)+"&beforeId="+UUID.fromString(beforeId);
        }
        return json.fromJson(request(path,null),PostPage.class);
    }
    public VoteResult vote(String community,String post,int value)throws Exception {
        return json.fromJson(request("/api/communities/"+UUID.fromString(community)+"/posts/"+UUID.fromString(post)+"/vote",
                value==0?null:json.toJson(Map.of("value",value)),"application/json",value==0?"DELETE":"PUT"),VoteResult.class);
    }
    public Post createPost(String communityId,UUID requestKey,String title,String body) throws Exception {
        return createPost(communityId,requestKey,title,body,null);
    }
    public Post createPost(String communityId,UUID requestKey,String title,String body,String tagId) throws Exception {
        var data=new LinkedHashMap<String,String>();
        data.put("requestKey",requestKey.toString());data.put("title",title);data.put("body",body);
        var payload=new LinkedHashMap<String,Object>(data);
        if(tagId!=null)payload.put("tagIds",List.of(UUID.fromString(tagId)));
        return json.fromJson(request("/api/communities/"+UUID.fromString(communityId)+"/posts",
                json.toJson(payload),"application/json"),Post.class);
    }
    public List<Tag> tags(String id) throws Exception { return List.of(json.fromJson(request("/api/communities/"+UUID.fromString(id)+"/tags",null),Tag[].class)); }
    public AcademicContext context(String id) throws Exception {return json.fromJson(request("/api/communities/"+UUID.fromString(id)+"/context",null),AcademicContext.class);}
    public Administration administration(String id) throws Exception {return json.fromJson(request("/api/communities/"+UUID.fromString(id)+"/administration",null),Administration.class);}
    public void settings(String id,String name,String description,String rules,long version,String offeringId,boolean open) throws Exception {
        var data=new LinkedHashMap<String,Object>();data.put("name",name);data.put("description",description);data.put("rules",rules);data.put("version",version);data.put("open",open);
        data.put("offeringId",offeringId==null||offeringId.isBlank()?null:UUID.fromString(offeringId));
        request("/api/communities/"+UUID.fromString(id),json.toJson(data),"application/json","PUT");
    }
    public void member(String id,String accountId,String login,String role,String state) throws Exception {
        var data=new LinkedHashMap<String,Object>();data.put("accountId",accountId);data.put("login",login);data.put("role",role);data.put("state",state);
        request("/api/communities/"+UUID.fromString(id)+"/members",json.toJson(data),"application/json","PUT");
    }
    public void tag(String id,String tagId,String name,boolean active) throws Exception {
        var data=new LinkedHashMap<String,Object>();data.put("id",tagId);data.put("name",name);data.put("active",active);
        request("/api/communities/"+UUID.fromString(id)+"/tags",json.toJson(data),"application/json","PUT");
    }
    public void assignTag(String id,String postId,String tagId) throws Exception {
        request("/api/communities/"+UUID.fromString(id)+"/posts/"+UUID.fromString(postId)+"/tags",
                json.toJson(Map.of("tagIds",tagId==null?List.of():List.of(UUID.fromString(tagId)))),"application/json","PUT");
    }
    public List<Comment> comments(String communityId,String postId) throws Exception {
        return List.of(json.fromJson(request("/api/communities/"+UUID.fromString(communityId)+"/posts/"+UUID.fromString(postId)+"/comments",null),Comment[].class));
    }
    public Comment comment(String communityId,String postId,String body) throws Exception {
        return json.fromJson(request("/api/communities/"+UUID.fromString(communityId)+"/posts/"+UUID.fromString(postId)+"/comments",json.toJson(Map.of("body",body)),"application/json"),Comment.class);
    }
    public void editComment(String communityId,String commentId,String body) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/comments/"+UUID.fromString(commentId),json.toJson(Map.of("body",body)),"application/json","PATCH");
    }
    public void deleteComment(String communityId,String commentId) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/comments/"+UUID.fromString(commentId),null,"application/json","DELETE");
    }
    public void editPost(String communityId,String postId,String title,String body) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/posts/"+UUID.fromString(postId),json.toJson(Map.of("title",title,"body",body)),"application/json","PATCH");
    }
    public void deletePost(String communityId,String postId) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/posts/"+UUID.fromString(postId),null,"application/json","DELETE");
    }
    public void report(String communityId,String targetType,String targetId,String reason) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/reports",json.toJson(Map.of("targetType",targetType,"targetId",UUID.fromString(targetId),"reason",reason)),"application/json");
    }
    public List<Report> reports(String communityId) throws Exception {
        return List.of(json.fromJson(request("/api/communities/"+UUID.fromString(communityId)+"/moderation/reports",null),Report[].class));
    }
    public ReportPage reportPage(String communityId,String status,String beforeTime,String beforeId) throws Exception {
        String path="/api/communities/"+UUID.fromString(communityId)+"/moderation/reports?page=true&limit=10&status="+encode(status);
        if(beforeTime!=null&&beforeId!=null)path+="&beforeTime="+encode(beforeTime)+"&beforeId="+UUID.fromString(beforeId);
        return json.fromJson(request(path,null),ReportPage.class);
    }
    public void hide(String communityId,String targetType,String targetId,String reason) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/moderation/hide",json.toJson(Map.of("targetType",targetType,"targetId",UUID.fromString(targetId),"reason",reason)),"application/json");
    }
    public void resolveReport(String communityId,String reportId,String decision,String note) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/moderation/reports/"+UUID.fromString(reportId)+"/resolution",json.toJson(Map.of("decision",decision,"note",note)),"application/json");
    }
    public void hideReported(String communityId,String reportId,String note) throws Exception {
        request("/api/communities/"+UUID.fromString(communityId)+"/moderation/reports/"+UUID.fromString(reportId)+"/hide",json.toJson(Map.of("decision","RESOLVED","note",note)),"application/json");
    }
    public List<Subject> library() throws Exception {
        return List.of(json.fromJson(request("/api/me/library",null),Subject[].class));
    }
    public Detail detail(String offeringId) throws Exception {
        return json.fromJson(request("/api/me/library/"+UUID.fromString(offeringId),null),Detail.class);
    }
    public void logout() throws Exception { try { request("/api/auth/logout",""); } finally { clear(); } }
    public String accountId() { return accountId; }
    public void clear() { cookies.getCookieStore().removeAll(); csrf=null; accountId=null; }
    private static String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
}
