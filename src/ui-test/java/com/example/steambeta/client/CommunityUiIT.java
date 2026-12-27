package com.example.steambeta.client;

import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.*;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;
import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.MethodName.class)
@Timeout(value=180,unit=TimeUnit.SECONDS)
class CommunityUiIT extends ApplicationTest {
    static UiEnvironment environment;
    Stage window;
    @BeforeAll static void infrastructure()throws Exception{environment=new UiEnvironment();System.setProperty("replica.api.url",environment.url());}
    @AfterAll static void cleanup()throws Exception{try{if(environment!=null)environment.close();}finally{System.clearProperty("replica.api.url");}}
    @AfterEach void asynchronousErrorsMustFail()throws Throwable{WaitForAsyncUtils.waitForFxEvents();WaitForAsyncUtils.checkException();}
    @BeforeEach void scenarioName(TestInfo info){System.out.println("UI scenario: "+info.getTestMethod().orElseThrow().getName());}
    @Override public void start(Stage stage){window=stage;new AcademicWindow(stage).open();stage.setX(0);stage.setY(0);stage.setWidth(1600);stage.setHeight(1200);}
    @RegisterExtension final TestWatcher evidence=new TestWatcher(){
        @Override public void testFailed(ExtensionContext context,Throwable failure){
            try{interact(()->{window.getScene().getRoot().lookupAll(".password-field").forEach(n->((PasswordField)n).clear());
                var path=Path.of("target/ui-failures",context.getRequiredTestMethod().getName()+".png");
                try{Files.createDirectories(path.getParent());Files.writeString(path.resolveSibling(path.getFileName()+".txt"),window.getScene().getRoot().lookupAll(".label").stream().map(n->((Label)n).getText()).filter(Objects::nonNull).reduce("",(a,b)->a+"\n"+b));Files.writeString(path.resolveSibling(path.getFileName()+".failure.txt"),failure.getClass().getName()+"\n"+Arrays.stream(failure.getStackTrace()).filter(frame->frame.getClassName().startsWith("com.example")).map(Object::toString).reduce("",(a,b)->a+"\n"+b));org.testfx.api.FxService.serviceContext().getCaptureSupport().saveImage(capture(window.getScene().getRoot()).getImage(),path);}catch(Exception e){failure.addSuppressed(e);}});
            }catch(Exception e){failure.addSuppressed(e);}
        }
    };
    <T>T fx(Supplier<T> action){var value=new AtomicReference<T>();interact(()->value.set(action.get()));return value.get();}
    Node find(String selector){return fx(()->window.getScene().getRoot().lookup(selector));}
    void until(String description,BooleanSupplier condition){try{WaitForAsyncUtils.waitFor(20,TimeUnit.SECONDS,()->{try{WaitForAsyncUtils.checkException();}catch(Throwable error){throw new AssertionError("Asynchronous UI failure",error);}return condition.getAsBoolean();});}catch(Exception e){throw new AssertionError("UI condition timed out: "+description,e);}}
    void ready(String selector){until(selector,()->find(selector)!=null);}
    void show(Node node){interact(()->{for(Parent p=node.getParent();p!=null;p=p.getParent())if(p instanceof ScrollPane scroll){
        double range=scroll.getContent().getBoundsInLocal().getHeight()-scroll.getViewportBounds().getHeight();
        if(range>0){double delta=node.localToScene(node.getBoundsInLocal()).getMinY()-scroll.localToScene(scroll.getBoundsInLocal()).getMinY()-scroll.getViewportBounds().getHeight()/2;
            scroll.setVvalue(Math.max(0,Math.min(1,scroll.getVvalue()+delta/range)));}
    } });}
    void tap(String selector){ready(selector);var node=find(selector);show(node);clickOn(node);}
    void text(String selector,String value){ready(selector);var n=find(selector);show(n);clickOn(n).push(KeyCode.CONTROL,KeyCode.A).push(KeyCode.BACK_SPACE);if(!value.isEmpty())write(value);}
    void button(String caption){until(caption,()->fx(()->window.getScene().getRoot().lookupAll(".button").stream().anyMatch(n->((Button)n).getText().equals(caption))));
        Node n=fx(()->window.getScene().getRoot().lookupAll(".button").stream().filter(b->((Button)b).getText().equals(caption)).findFirst().orElseThrow());show(n);clickOn(n);}
    boolean hasText(String value){return fx(()->window.getScene().getRoot().lookupAll(".label").stream().anyMatch(n->((Label)n).getText()!=null&&((Label)n).getText().contains(value)));}
    void sees(String value){until(value,()->hasText(value));}
    void login(UiEnvironment.User user){text("#loginIdentifier",user.login());text("#loginPassword",user.password());tap("#loginButton");ready("#communityStatus");until("communities loaded",()->!fx(()->((Label)find("#communityStatus")).getText()).startsWith("Cargando"));}
    void logout(){tap("#logoutButton");ready("#loginIdentifier");}
    void enter(String name){sees(name);Node card=fx(()->window.getScene().getRoot().lookupAll(".label").stream().filter(n->name.equals(((Label)n).getText())).findFirst().orElseThrow().getParent());
        Node enter=fx(()->card.lookupAll(".button").stream().filter(n->((Button)n).getText().equals("Entrar a la comunidad")).findFirst().orElseThrow());show(enter);clickOn(enter);ready("#postList");until("feed loaded",()->hasText("Publicaciones de")||hasText("Aún no hay"));}
    void focus(Stage stage){window=stage;targetWindow(stage);interact(()->{stage.toFront();stage.requestFocus();});until("window focus",()->fx(stage::isFocused));}
    java.util.List<String> options(){ready("#communityOptions");return fx(()->((MenuButton)find("#communityOptions")).getItems().stream().map(MenuItem::getText).toList());}
    void option(String caption){tap("#communityOptions");until("menu "+caption,()->!lookup(caption).queryAll().isEmpty());clickOn(caption);}
    void publish(String title,String body){tap("#newPost");text("#postTitle",title);text("#postBody",body);tap("#publishButton");sees(title);}
    void search(String value){var busy=new AtomicBoolean();var more=(Button)find("#olderPosts");interact(()->more.disableProperty().addListener((o,old,current)->{if(current)busy.set(true);}));text("#postSearch",value);until("search response applied",()->busy.get()&&!fx(more::isDisable));}
    void rejectedProfileSave(){var busy=new AtomicBoolean();var save=fx(()->(Button)window.getScene().getRoot().lookupAll(".button").stream().filter(n->((Button)n).getText().equals("Guardar perfil")).findFirst().orElseThrow());interact(()->save.disableProperty().addListener((o,old,current)->{if(current)busy.set(true);}));show(save);clickOn(save);until("profile validation response",()->busy.get()&&!fx(save::isDisable));sees("Revisa los datos");}
    java.util.List<String> visiblePostIds(){return fx(()->((VBox)find("#postList")).getChildren().stream().map(Node::getId).toList());}
    void saveProfile(){Node previous=find("#profileAlias");button("Guardar perfil");until("profile reload after save",()->find("#profileAlias")!=null&&find("#profileAlias")!=previous);}
    void choose(String selector,Predicate<Object> match){var combo=(ComboBox<?>)find(selector);until("combo choice",()->fx(()->combo.getItems().stream().anyMatch(match)));
        Object item=fx(()->combo.getItems().stream().filter(match).findFirst().orElseThrow());show(combo);clickOn(combo);
        until("popup item",()->lookup(".list-cell").queryAll().stream().anyMatch(n->n instanceof ListCell<?> cell&&Objects.equals(cell.getItem(),item)&&cell.getScene().getWindow()!=window));
        Node cell=lookup(".list-cell").queryAll().stream().filter(n->n instanceof ListCell<?> c&&Objects.equals(c.getItem(),item)&&c.getScene().getWindow()!=window).findFirst().orElseThrow();clickOn(cell);}
    void modalText(String css,String value){until("dialog",()->!lookup(".dialog-pane").queryAll().isEmpty());var field=lookup(".dialog-pane "+css).query();clickOn(field).push(KeyCode.CONTROL,KeyCode.A).write(value);}
    void modalButton(String value){clickOn(lookup(".dialog-pane").queryAs(DialogPane.class).lookupButton("OK".equals(value)?ButtonType.OK:ButtonType.CANCEL));}
    record Fixture(UiEnvironment.User a,UiEnvironment.User b,UiEnvironment.User mod,UiEnvironment.User empty,UUID group,String title){}
    Fixture fixture(String label)throws Exception{var a=environment.user(label+" A");var b=environment.user(label+" B");var mod=environment.user(label+" Mod");var empty=environment.user(label+" Empty");String name=label+" community";UUID c=environment.community(name);environment.join(c,a,"ADMIN");environment.join(c,b,"MEMBER");environment.join(c,mod,"MODERATOR");return new Fixture(a,b,mod,empty,c,name);}
    ApiClient.Post seed(Fixture f,String title)throws Exception{var api=environment.as(f.a());try{return api.createPost(f.group().toString(),UUID.randomUUID(),title,"Synthetic body");}finally{api.logout();}}

    @Test void a_conversationAndSessionIsolation()throws Exception{
        var f=fixture("Conversation");login(f.a());enter(f.title());publish("UI question","UI question body");
        String post=fx(()->((VBox)find("#postList")).getChildren().getFirst().getId().substring(5));logout();login(f.b());enter(f.title());sees("UI question body");
        Node card=find("#post-"+post);assertFalse(fx(()->card.lookupAll(".button").stream().map(n->((Button)n).getText()).anyMatch(s->s.equals("Editar")||s.equals("Eliminar"))));
        ready("#commentInput-"+post);text("#commentInput-"+post,"UI reply");tap("#commentSubmit-"+post);sees("UI reply");button("Editar comentario");modalText(".text-area","Edited reply");clickOn("Guardar");sees("Edited reply");
        button("Eliminar comentario");until("confirmation",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");sees("Comentario eliminado u ocultado.");logout();login(f.empty());sees("Todavía no perteneces");assertNull(find("#postList"));assertFalse(hasText("UI question"));
    }
    @Test void b_recentPaginationHasNoDuplicates()throws Exception{
        var f=fixture("Pagination");for(int i=0;i<12;i++)seed(f,String.format("Page %02d",i));
        environment.sql("update replica.community_post set created_at='2026-01-01'::timestamptz + (substring(title from 6)::int * interval '1 second') where community_id=?",f.group());
        login(f.b());enter(f.title());until("ten posts",()->fx(()->((VBox)find("#postList")).getChildren().size())==10);sees("Page 11");
        tap("#olderPosts");until("twelve posts",()->fx(()->((VBox)find("#postList")).getChildren().size())==12);
        var ids=fx(()->((VBox)find("#postList")).getChildren().stream().map(Node::getId).toList());assertEquals(12,new HashSet<>(ids).size());
        var titles=fx(()->((VBox)find("#postList")).getChildren().stream().map(n->((Label)((VBox)n).getChildren().getFirst()).getText()).toList());
        for(int i=0;i<12;i++)assertEquals(String.format("Page %02d",11-i),titles.get(i));
    }
    @Test void c_moderationAndCommunityBoundary()throws Exception{
        var f=fixture("Moderation");var post=seed(f,"Reported UI post");UUID other=environment.community("Other moderation community");environment.join(other,f.mod(),"MEMBER");
        login(f.b());enter(f.title());button("Reportar");modalText(".text-field","UI report reason");modalButton("OK");until("report acknowledgement",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");logout();
        login(f.mod());enter(f.title());option("Reportes y moderación");sees("UI report reason");button("Ocultar y resolver");sees("No hay reportes pendientes.");button("Volver a la comunidad");sees("Aún no hay publicaciones");logout();
        login(f.b());enter(f.title());sees("Aún no hay publicaciones");assertNull(find("#post-"+post.id()));logout();login(f.mod());enter("Other moderation community");assertFalse(options().contains("Reportes y moderación"));
        var api=environment.as(f.mod());try{var failure=assertThrows(ApiClient.Failure.class,()->api.reports(other.toString()));assertEquals(404,failure.status());}finally{api.logout();}
    }
    @Test void ca_reportStatesPaginationConflictAndRetry()throws Exception{
        var f=fixture("Report queue");var reporter=environment.as(f.b());
        try{for(int i=0;i<12;i++){var post=seed(f,"Queue post "+i);reporter.report(f.group().toString(),"POST",post.id(),"Queue reason "+i);}}finally{reporter.logout();}
        environment.sql("update replica.community_report set created_at='2026-01-01'::timestamptz where community_id=?",f.group());
        var moderator=environment.as(f.mod());List<ApiClient.Report> expected;
        try{expected=moderator.reports(f.group().toString()).stream().sorted(Comparator.comparing(ApiClient.Report::id).reversed()).toList();}finally{moderator.logout();}
        login(f.mod());enter(f.title());option("Reportes y moderación");until("first ten reports",()->reportIds().size()==10);
        assertEquals(expected.subList(0,10).stream().map(r->"report-"+r.id()).toList(),reportIds());
        environment.stopBackend();tap("#olderReports");sees("No se pudo confirmar la respuesta");assertEquals(10,reportIds().size());
        environment.startBackend();tap("#olderReports");ready("#loginIdentifier");sees("La sesión venció");
        login(f.mod());enter(f.title());option("Reportes y moderación");until("restored first page",()->reportIds().size()==10);
        tap("#olderReports");until("twelve reports after retry",()->reportIds().size()==12);
        assertEquals(expected.stream().map(r->"report-"+r.id()).toList(),reportIds());assertEquals(12,new HashSet<>(reportIds()).size());assertTrue(fx(()->find("#olderReports").isDisable()));
        var competing=environment.as(f.a());try{competing.resolveReport(f.group().toString(),expected.getFirst().id(),"DISMISSED","Concurrent review");}finally{competing.logout();}
        tap("#hideReport-"+expected.getFirst().id());sees("Otro moderador ya resolvió este reporte");until("conflicting report refreshed",()->find("#report-"+expected.getFirst().id())==null);
        tap("#dismissReport-"+expected.get(1).id());until("resolved item removed",()->find("#report-"+expected.get(1).id())==null);
        choose("#reportState",o->o.equals("DISMISSED"));until("dismissed history",()->reportIds().size()==2);sees("Estado: Descartado");
        assertNull(find("#hideReport-"+expected.getFirst().id()));assertNull(find("#dismissReport-"+expected.getFirst().id()));
        choose("#reportState",o->o.equals("RESOLVED"));sees("No hay reportes en este estado.");assertTrue(reportIds().isEmpty());
        choose("#reportState",o->o.equals("OPEN"));until("remaining open queue",()->reportIds().size()==10);
        tap("#hideReport-"+expected.get(2).id());until("hidden report removed",()->find("#report-"+expected.get(2).id())==null);
        choose("#reportState",o->o.equals("RESOLVED"));until("resolved history",()->reportIds().size()==1);sees("Estado: Resuelto");sees("Estado del contenido: Oculto");sees("Contenido ya eliminado u oculto.");assertNull(find("#hideReport-"+expected.get(2).id()));
    }
    List<String> reportIds(){return fx(()->find("#reportList")==null?List.of():((VBox)find("#reportList")).getChildren().stream().map(Node::getId).toList());}
    @Test void d_votesSearchAndPersistence()throws Exception{
        var f=fixture("Votes");var api=environment.as(f.a());ApiClient.Post post;
        try{api.tag(f.group().toString(),null,"Algorithms",true);String tag=api.tags(f.group().toString()).getFirst().id();post=api.createPost(f.group().toString(),UUID.randomUUID(),"Literal %_ ÁLGEBRA","Unique body needle",tag);api.createPost(f.group().toString(),UUID.randomUUID(),"Newer untagged post","Ordinary body");}finally{api.logout();}
        login(f.b());enter(f.title());
        voteButton(post.id(),"▲ Útil");sees("Utilidad: 1");voteButton(post.id(),"▲ Seleccionado");until("vote withdrawn",()->postText(post.id(),"Utilidad: 0"));voteButton(post.id(),"▼ Menos útil");sees("Utilidad: -1");voteButton(post.id(),"▲ Útil");until("positive vote",()->postText(post.id(),"Utilidad: 1"));logout();login(f.b());enter(f.title());sees("Utilidad: 1");
        assertTrue(fx(()->window.getScene().getRoot().lookupAll(".button").stream().anyMatch(n->((Button)n).getText().equals("▲ Seleccionado"))));
        search("needle");assertEquals(List.of("post-"+post.id()),visiblePostIds());
        search("");until("unfiltered posts",()->visiblePostIds().size()==2);choose("#tagFilter",t->((ApiClient.Tag)t).name().equals("Algorithms"));until("tag filter applied",()->visiblePostIds().equals(List.of("post-"+post.id())));
        search("needle");assertEquals(List.of("post-"+post.id()),visiblePostIds());
        search("Ordinary");assertTrue(visiblePostIds().isEmpty());
        search("");until("tag retained after search",()->visiblePostIds().equals(List.of("post-"+post.id())));
        choose("#tagFilter",t->((ApiClient.Tag)t).id()==null);until("all tags restored",()->visiblePostIds().size()==2);
        search("%_");assertEquals(List.of("post-"+post.id()),visiblePostIds());search("álgebra");assertEquals(List.of("post-"+post.id()),visiblePostIds());search("algebra");sees("Ninguna publicación coincide");assertTrue(visiblePostIds().isEmpty());search("");until("all posts",()->visiblePostIds().size()==2);
        choose("#tagFilter",o->((ApiClient.Tag)o).id()==null);choose("#postOrder",o->o.equals("Puntuación"));sees("Orden por puntuación actual");
        assertEquals("post-"+post.id(),fx(()->((VBox)find("#postList")).getChildren().getFirst().getId()));
        choose("#postOrder",o->o.equals("Recientes"));until("recent order applied",()->fx(()->((Label)((VBox)((VBox)find("#postList")).getChildren().getFirst()).getChildren().getFirst()).getText()).equals("Newer untagged post"));
        logout();login(f.a());enter(f.title());
        var ownVotes=fx(()->find("#post-"+post.id()).lookupAll(".button").stream().filter(n->((Button)n).getText().equals("▲ Útil")||((Button)n).getText().equals("▼ Menos útil")).toList());assertEquals(2,ownVotes.size());assertTrue(fx(()->ownVotes.stream().allMatch(Node::isDisable)));
    }
    void voteButton(String id,String caption){Node button=fx(()->find("#post-"+id).lookupAll(".button").stream().filter(n->((Button)n).getText().equals(caption)).findFirst().orElseThrow());show(button);clickOn(button);}
    boolean postText(String id,String text){return fx(()->find("#post-"+id)!=null&&find("#post-"+id).lookupAll(".label").stream().anyMatch(n->((Label)n).getText().equals(text)));}
    @Test void da_publishingClearsSearchAndCommentingKeepsTagFilter()throws Exception{
        var f=fixture("Keep filter");var api=environment.as(f.a());ApiClient.Post tagged;
        try{api.tag(f.group().toString(),null,"Graphs",true);tagged=api.createPost(f.group().toString(),UUID.randomUUID(),"Tagged post","Body",api.tags(f.group().toString()).getFirst().id());api.createPost(f.group().toString(),UUID.randomUUID(),"Plain post","Body");}finally{api.logout();}
        login(f.b());enter(f.title());choose("#tagFilter",t->((ApiClient.Tag)t).name().equals("Graphs"));until("tag filter",()->visiblePostIds().equals(List.of("post-"+tagged.id())));
        text("#commentInput-"+tagged.id(),"Kept in place");tap("#commentSubmit-"+tagged.id());sees("Kept in place");assertEquals(List.of("post-"+tagged.id()),visiblePostIds());
        search("nothing matches");sees("Ninguna publicación coincide");
        publish("Visible after search","Body");sees("Publicación guardada.");assertEquals(2,visiblePostIds().size());
    }
    @Test void e_profileValidationAndPersistence()throws Exception{
        var f=fixture("Profile");login(f.a());button("Mi perfil");ready("#profileAlias");text("#profileAlias","x");rejectedProfileSave();
        text("#profileAlias","Updated UI alias");text("#profileDescription","x".repeat(301));rejectedProfileSave();
        text("#profileDescription","UI description");text("#profileUniversity","Declared university");text("#profileCareer","Declared career");saveProfile();
        until("persisted description",()->find("#profileDescription")!=null&&fx(()->((TextArea)find("#profileDescription")).getText()).equals("UI description"));
        logout();login(f.a());button("Mi perfil");ready("#profileAlias");assertEquals("Updated UI alias",fx(()->((TextField)find("#profileAlias")).getText()));
        assertEquals("UI description",fx(()->((TextArea)find("#profileDescription")).getText()));
        assertEquals("Declared university",fx(()->((TextField)find("#profileUniversity")).getText()));
        assertEquals("Declared career",fx(()->((TextField)find("#profileCareer")).getText()));sees("identidad institucional no verificada");
    }
    @Test void g_administrationRulesTagsAndLastAdmin()throws Exception{
        var f=fixture("Administration");login(f.a());enter(f.title());option("Administrar comunidad");ready("#adminRules");text("#adminRules","Updated UI rules");button("Guardar datos y reglas");enter(f.title());sees("Updated UI rules");
        option("Administrar comunidad");ready("#tagName");text("#tagName","UI label");button("Guardar etiqueta");ready("#adminTags");choose("#adminTags",o->((ApiClient.Tag)o).name().equals("UI label"));
        button("Mis comunidades");enter(f.title());choose("#tagFilter",o->((ApiClient.Tag)o).name().equals("UI label"));publish("UI tagged question","Tagged body");choose("#tagFilter",o->((ApiClient.Tag)o).name().equals("UI label"));sees("UI tagged question");
        option("Administrar comunidad");ready("#adminTags");choose("#adminTags",o->((ApiClient.Tag)o).name().equals("UI label"));tap("#tagActive");button("Guardar etiqueta");ready("#adminTags");
        button("Mis comunidades");enter(f.title());until("tags loaded",()->fx(()->((ComboBox<?>)find("#tagFilter")).getItems().size())==1);assertEquals(1,fx(()->((ComboBox<?>)find("#tagFilter")).getItems().size()));
        option("Administrar comunidad");ready("#adminMembers");var list=(ListView<?>)find("#adminMembers");show(list);clickOn(f.a().alias()+" · Administrador · Activo");choose("#memberRole",o->o.equals("MEMBER"));button("Guardar membresía y rol");sees("Debe quedar al menos un administrador activo");
    }
    @Test void h_suspensionAndReactivationWithOpenSession()throws Exception{
        var f=fixture("Suspension");var primary=window;login(f.b());enter(f.title());
        interact(()->{window=new Stage();new AcademicWindow(window).open();window.setX(0);window.setY(0);window.setWidth(1600);window.setHeight(1200);});focus(window);login(f.a());enter(f.title());option("Administrar comunidad");ready("#adminMembers");
        clickOn(f.b().alias()+" · Miembro · Activo");choose("#memberState",o->o.equals("SUSPENDED"));button("Guardar membresía y rol");sees(f.title());var adminWindow=window;
        window=primary;focus(window);button("Actualizar");until("permission dialog",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");sees("Todavía no perteneces");assertNull(find("#postList"));
        window=adminWindow;focus(window);enter(f.title());option("Administrar comunidad");ready("#adminMembers");clickOn(f.b().alias()+" · Miembro · Suspendido");choose("#memberState",o->o.equals("ACTIVE"));button("Guardar membresía y rol");sees(f.title());
        window=primary;focus(window);button("Actualizar comunidades");sees(f.title());enter(f.title());sees("Aún no hay publicaciones");
    }
    @Test void i_twoIndependentSessionsCannotOverwriteProfileVersion()throws Exception{
        var f=fixture("Version");login(f.a());button("Mi perfil");ready("#profileAlias");var first=window;
        interact(()->{window=new Stage();new AcademicWindow(window).open();window.setX(0);window.setY(0);window.setWidth(1600);window.setHeight(1200);});focus(window);login(f.a());button("Mi perfil");ready("#profileAlias");var second=window;
        window=first;focus(window);text("#profileDescription","Winning description");saveProfile();
        window=second;focus(window);text("#profileDescription","Stale description");button("Guardar perfil");sees("El perfil cambió en otra ventana");button("Mi perfil");ready("#profileDescription");assertEquals("Winning description",fx(()->((TextArea)find("#profileDescription")).getText()));
    }
    @Test void j_publicProfileActivityAndRevocation()throws Exception{
        var f=fixture("Privacy");var post=seed(f,"Visible profile activity");UUID privateGroup=environment.community("Private UI community");environment.join(privateGroup,f.a(),"ADMIN");
        var api=environment.as(f.a());try{
            api.createPost(privateGroup.toString(),UUID.randomUUID(),"Private profile activity","Excluded private body");
            var hidden=api.createPost(f.group().toString(),UUID.randomUUID(),"Hidden profile activity","Excluded hidden body");api.hide(f.group().toString(),"POST",hidden.id(),"Synthetic hidden fixture");
            var deleted=api.createPost(f.group().toString(),UUID.randomUUID(),"Deleted profile activity","Excluded deleted body");api.deletePost(f.group().toString(),deleted.id());
        }finally{api.logout();}
        login(f.b());enter(f.title());button("Perfil del autor");sees("Actividad visible para ti");sees("Visible profile activity");assertFalse(hasText("Private profile activity"));assertFalse(hasText("Hidden profile activity"));assertFalse(hasText("Deleted profile activity"));assertNull(find("#profileAlias"));sees("no verificada");
        environment.sql("update replica.community_membership set state='REMOVED' where community_id=? and account_id=?",f.group(),UUID.fromString(f.b().id()));
        // Reload via an actual navigation action; stale profile data must be retired.
        button("Actualizar perfil");until("revocation notice",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");sees("Todavía no perteneces");assertFalse(hasText("Visible profile activity"));
        var outsider=environment.as(f.empty());try{assertEquals(404,assertThrows(ApiClient.Failure.class,()->outsider.publicProfile(f.a().id())).status());}finally{outsider.logout();}
    }
    @Test void f_backendFailureAndSessionExpiry()throws Exception{
        var f=fixture("Resilience");login(f.b());enter(f.title());environment.stopBackend();button("Actualizar");sees("Comprueba la conexión");
        button("Mis comunidades");sees("Comprueba la conexión");assertNotNull(find("#logoutButton"));environment.startBackend();button("Actualizar comunidades");ready("#loginIdentifier");sees("La sesión venció");login(f.b());sees(f.title());
    }
    @Test void l_createJoinAndCustomizeAvatar()throws Exception{
        var owner=environment.user("Creator");var guest=environment.user("Joiner");String name="Open "+UUID.randomUUID();
        login(owner);tap("#createCommunity");text("#communityName",name);tap("#saveCommunity");sees("Comunidad creada");publish("First post","Hello");logout();
        login(guest);sees(name);var api=environment.as(guest);String id;try{id=api.openCommunities().stream().filter(c->c.name().equals(name)).findFirst().orElseThrow().id();}finally{api.logout();}
        tap("#join-"+id);sees("Te uniste a la comunidad.");sees("First post");
        button("Mi perfil");tap("#editCredential");ready("#trait-0");String before=fx(()->((Label)find("#trait-0")).getText());tap("#next-0");
        String chosen=fx(()->((Label)find("#trait-0")).getText());assertNotEquals(before,chosen);tap("#saveCredential");tap("#editCredential");ready("#trait-0");assertEquals(chosen,fx(()->((Label)find("#trait-0")).getText()));
    }
    @Test void m_takenIdentifierIsExplainedAndPasswordKept()throws Exception{
        var taken=environment.user("Taken");tap("#openRegistration");text("#registerAlias","Another alias");text("#registerLogin",taken.login());text("#registerPassword","long-enough-password");text("#registerConfirmation","long-enough-password");tap("#registerButton");
        sees("ya tiene una cuenta");assertEquals("long-enough-password",fx(()->((PasswordField)find("#registerPassword")).getText()));
    }
    @Test void n_leaveReopenAndRejoinCommunity()throws Exception{
        var f=fixture("Leaving");login(f.a());enter(f.title());option("Salir de la comunidad");until("leave confirmation",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");
        until("last administrator notice",()->lookup(".dialog-pane").queryAll().stream().anyMatch(n->String.valueOf(((DialogPane)n).getContentText()).contains("al menos un administrador")));modalButton("OK");
        option("Administrar comunidad");ready("#adminOpen");assertFalse(fx(()->((CheckBox)find("#adminOpen")).isSelected()));tap("#adminOpen");button("Guardar datos y reglas");sees("Elige una comunidad");logout();
        login(f.b());enter(f.title());option("Salir de la comunidad");until("leave confirmation",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");
        sees("Todavía no perteneces");tap("#join-"+f.group());sees("Te uniste a la comunidad.");
    }
    @Test void o_dailyReportShowsQuotaAndLevels()throws Exception{
        var f=fixture("Report");var post=seed(f,"Energy source");
        for(int i=0;i<3;i++){var voter=environment.user("Voter "+i);environment.join(f.group(),voter,"MEMBER");var api=environment.as(voter);try{api.vote(f.group().toString(),post.id(),1);}finally{api.logout();}}
        login(f.b());enter(f.title());tap("#dailyReport");sees("ENERGÍA 1 / 6");sees("Faltan 5 aportes");sees("NIVEL II · Energía 3");sees("(tú)");
    }
    @Test void p_passwordChangeThroughTheInterface()throws Exception{
        var user=environment.user("Password");String next="ui-replacement-password";login(user);button("Mi perfil");tap("#changePassword");
        text("#currentPassword","not-the-password");text("#newPassword",next);text("#repeatPassword",next);tap("#savePassword");sees("La contraseña actual no es correcta.");
        text("#currentPassword",user.password());tap("#savePassword");until("password notice",()->!lookup(".dialog-pane").queryAll().isEmpty());modalButton("OK");logout();
        login(new UiEnvironment.User(user.login(),next,user.alias(),user.id()));
    }
    @Test void k_registrationThroughTheInterface()throws Exception{
        String login="ui.register."+UUID.randomUUID(),password=UUID.randomUUID().toString();
        tap("#openRegistration");text("#registerAlias","Registered through UI");text("#registerLogin",login);
        text("#registerPassword",password);text("#registerConfirmation",password);tap("#registerButton");
        ready("#loginIdentifier");sees("Cuenta creada. Ya puedes iniciar sesión.");
        login(new UiEnvironment.User(login,password,"Registered through UI",""));sees("Todavía no perteneces");sees("Registered through UI");
    }
}
