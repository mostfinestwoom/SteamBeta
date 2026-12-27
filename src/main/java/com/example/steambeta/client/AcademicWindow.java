package com.example.steambeta.client;

import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javafx.beans.property.SimpleObjectProperty;

public final class AcademicWindow {
    private static final String BRAND="SteamBeta";
    private final Stage stage;
    private final BorderPane root=new BorderPane();
    private final StackPane layers=new StackPane(root);
    private final SessionScope scope=new SessionScope();
    private final ExecutorService workers=Executors.newFixedThreadPool(4,r->{var t=new Thread(r,"campus-http");t.setDaemon(true);return t;});
    private ApiClient api;
    private ApiClient.Identity identity;
    private boolean closing;
    private String discoveryCommunity,searchQuery="",sortOrder="recent",activeTag;
    private ListView<ApiClient.Subject> subjects;
    private VBox detail;
    private Label libraryStatus;
    private Label accessStatus;
    private Button refresh;
    public AcademicWindow(Stage stage) { this.stage=stage; }
    public void open() {
        stage.setTitle(BRAND+" | Comunidad universitaria");
        var scene=new Scene(layers,1120,740);
        scene.getStylesheets().add(getClass().getResource("academic.css").toExternalForm());
        stage.setScene(scene);stage.setMinWidth(900);stage.setMinHeight(620);
        stage.setOnCloseRequest(event->{event.consume();closeWindow();});
        access("");stage.show();
    }
    /** Cubre la ventana con la intro; el acceso queda desactivado debajo hasta que empieza a desvanecerse. */
    public void playIntro() {
        if(layers.getChildren().size()>1)return;
        root.setDisable(true);
        var intro=new Intro(()->{root.setDisable(false);if(root.lookup("#loginIdentifier") instanceof TextField login)login.requestFocus();},
                ()->layers.getChildren().setAll(root));
        layers.getChildren().add(intro);intro.requestFocus();
    }
    private Label label(String text,String style) { var l=new Label(text);l.getStyleClass().add(style);l.setWrapText(true);return l; }
    private Button button(String text,String style) { var b=new Button(text);b.getStyleClass().add(style);return b; }
    private VBox stack(Node... nodes) { var box=new VBox(16,nodes);box.setPadding(new Insets(30));return box; }
    private void access(String message) {
        access(message, "");
    }
    private void access(String message, String presetLogin) {
        discoveryCommunity=null;searchQuery="";sortOrder="recent";
        scope.reset();api=null;identity=null;
        if(subjects!=null){subjects.getItems().clear();subjects.getSelectionModel().clearSelection();}
        if(detail!=null)detail.getChildren().clear();
        root.setTop(null);root.setLeft(null);root.setBottom(null);
        // Botón temporal para probar la animación: borrar esta línea y su uso cuando ya no haga falta.
        var replay=button("Repetir intro","secondary");replay.setId("replayIntro");replay.setOnAction(event->playIntro());
        var intro=stack(Intro.emblem(72),label(BRAND,"brand"),label("Tu comunidad\nuniversitaria","display"),
                label("Comparte dudas y conversa con tu grupo. No necesitas una matrícula verificada.","muted"),label(Intro.MOTTO,"motto"),replay);
        intro.getStyleClass().add("intro");intro.setPrefWidth(370);intro.setAlignment(Pos.CENTER_LEFT);
        var login=new TextField();login.setId("loginIdentifier");login.setPromptText("Identificador de acceso");login.setAccessibleText("Identificador de acceso");
        login.setText(presetLogin);
        var password=new PasswordField();password.setId("loginPassword");password.setPromptText("Contraseña");password.setAccessibleText("Contraseña");
        var enter=button("Entrar","primary");enter.setId("loginButton");enter.setDefaultButton(true);enter.setMaxWidth(Double.MAX_VALUE);
        var createAccount=button("Crear una cuenta","secondary");createAccount.setId("openRegistration");
        createAccount.setOnAction(event->registration());
        var busy=new ProgressIndicator();busy.setPrefSize(24,24);busy.setVisible(false);busy.setManaged(false);
        accessStatus=label(message,"notice");accessStatus.setId("accessStatus");
        var form=stack(label("Acceso","title"),label("Entra con tu cuenta de "+BRAND+".","muted"),
                label("Identificador de acceso","field-label"),login,label("Contraseña","field-label"),password,enter,createAccount,busy,accessStatus);
        form.setMaxWidth(420);form.setAlignment(Pos.CENTER_LEFT);
        var center=new HBox(intro,new StackPane(form));HBox.setHgrow(center.getChildren().get(1),Priority.ALWAYS);root.setCenter(center);
        enter.setOnAction(event->{
            if(login.getText().isBlank() || password.getText().isEmpty()){accessError("Escribe tu identificador y contraseña.");return;}
            long epoch=scope.reset(); final ApiClient attempt;
            try {attempt=new ApiClient();}catch(Exception error){accessError("Revisa la dirección configurada del backend.");return;}
            String identifier=login.getText(),secret=password.getText();password.clear();
            enter.setDisable(true);createAccount.setDisable(true);login.setDisable(true);password.setDisable(true);busy.setManaged(true);busy.setVisible(true);accessStatus.setText("");
            work(()->attempt.login(identifier,secret),signedIdentity->{
                if(!scope.current(epoch)){attempt.clear();return;}
                api=attempt;identity=signedIdentity;home();
            },error->{
                if(!scope.current(epoch))return;
                attempt.clear();enter.setDisable(false);createAccount.setDisable(false);login.setDisable(false);password.setDisable(false);busy.setVisible(false);busy.setManaged(false);
                accessError(error instanceof ApiClient.Failure failure && failure.status()==401
                        ?"Identificador o contraseña incorrectos.":"No se pudo iniciar sesión. Comprueba el backend y vuelve a intentarlo.");
                password.requestFocus();
            });
        });
        Platform.runLater(login::requestFocus);
    }
    private void accessError(String text) { accessStatus.getStyleClass().setAll("label","error");accessStatus.setText(text); }
    private void library(ApiClient.Identity identity) {
        root.setBottom(null);
        var logout=button("Cerrar sesión","secondary");logout.setId("logoutButton");
        logout.setOnAction(event->logout());
        var communityHome=button("Mis comunidades","secondary");
        communityHome.setOnAction(event->home());
        var spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);
        var top=new HBox(20,label(BRAND,"brand"),label(identity.alias()+"\n"+identity.universityName(),"identity"),spacer,communityHome,logout);
        top.setAlignment(Pos.CENTER_LEFT);top.setPadding(new Insets(20,26,20,26));top.getStyleClass().add("topbar");root.setTop(top);
        subjects=new ListView<>();subjects.setId("subjectList");subjects.setAccessibleText("Mis materias");
        subjects.setCellFactory(list->new ListCell<>() {
            @Override protected void updateItem(ApiClient.Subject subject,boolean empty) {
                super.updateItem(subject,empty);setText(null);
                if(empty||subject==null){setGraphic(null);return;}
                var box=new VBox(6,label(subject.code(),"subject-code"),label(subject.name(),"subject-name"),
                        label(subject.termCode()+" / "+subject.sectionCode(),"muted"));box.setPadding(new Insets(12,8,12,8));
                setGraphic(box);setAccessibleText(subject.code()+" "+subject.name());
            }
        });
        subjects.getSelectionModel().selectedItemProperty().addListener((observable,old,selected)->{if(selected!=null)loadDetail(selected);});
        libraryStatus=label("Cargando materias…","muted");libraryStatus.setId("libraryStatus");
        refresh=button("Actualizar materias","secondary");refresh.setOnAction(event->loadLibrary());
        var side=stack(label("Mis materias","section-title"),subjects,libraryStatus,refresh);side.setPadding(new Insets(22,18,22,18));
        side.setPrefWidth(300);side.getStyleClass().add("sidebar");VBox.setVgrow(subjects,Priority.ALWAYS);root.setLeft(side);
        detail=stack(label("Selecciona una materia","title"));detail.setId("subjectDetail");
        var scroll=new ScrollPane(detail);scroll.setFitToWidth(true);root.setCenter(scroll);
    }
    private void loadLibrary() {
        long epoch=scope.generation();var current=api;
        // Retire any in-flight detail when refreshing the library.
        scope.select();subjects.setDisable(true);refresh.setDisable(true);libraryStatus.setText("Cargando materias…");
        work(current::library,rows->{
            if(!scope.current(epoch))return;
            subjects.getSelectionModel().clearSelection();subjects.getItems().setAll(rows);subjects.setDisable(false);refresh.setDisable(false);
            libraryStatus.setText(rows.isEmpty()?"Aún no tienes materias matriculadas.":rows.size()+" materias matriculadas");
            detail.getChildren().setAll(label(rows.isEmpty()?"Tu biblioteca está vacía":"Selecciona una materia","title"));
            if(!rows.isEmpty())subjects.getSelectionModel().selectFirst();
        },error->{if(!scope.current(epoch))return;if(expired(error))return;subjects.setDisable(false);refresh.setDisable(false);libraryStatus.setText("No se pudo cargar la biblioteca. Pulsa Actualizar materias.");});
    }
    private void loadDetail(ApiClient.Subject subject) {
        long epoch=scope.generation(),request=scope.select();var current=api;
        detail.getChildren().setAll(label("Cargando materia…","title"));
        work(()->current.detail(subject.offeringId()),data->{
            if(!scope.current(epoch,request))return;
            var summary=data.summary();
            String percent=summary.progressPercent()==null?"Sin requisitos obligatorios":summary.progressPercent().stripTrailingZeros().toPlainString()+"%";
            var bar=new ProgressBar(summary.progressPercent()==null?0:summary.progressPercent().doubleValue()/100);bar.setMaxWidth(Double.MAX_VALUE);bar.setAccessibleText("Progreso: "+percent);
            detail.getChildren().setAll(label(summary.code(),"subject-code"),label(summary.name(),"title"),
                    label("Período "+summary.termCode()+"   /   Sección "+summary.sectionCode(),"muted"),
                    label("Tu progreso","section-title"),label(percent,"progress-number"),bar,
                    label(summary.completedCount()+" de "+summary.requiredCount()+" actividades obligatorias completadas","muted"),
                    label("Actividades","section-title"));
            if(summary.progressPercent()==null)detail.getChildren().add(label("Esta edición no tiene actividades obligatorias; el progreso no se calcula.","muted"));
            if(data.activities().isEmpty())detail.getChildren().add(label("No hay actividades publicadas.","muted"));
            for(var activity:data.activities()) {
                var row=stack(label((activity.completed()?"✓  ":"○  ")+activity.name(),"activity-name"),
                        label((activity.required()?"Obligatoria":"Opcional")+" / "+(activity.completed()?"Completada":"Pendiente"),"muted"));
                row.setPadding(new Insets(14,18,14,18));row.getStyleClass().add("activity");detail.getChildren().add(row);
            }
        },error->{if(!scope.current(epoch,request))return;if(expired(error))return;detail.getChildren().setAll(label("No se pudo cargar esta materia. Selecciona otra o actualiza la biblioteca.","error"));});
    }
    private boolean expired(Throwable error) {
        if(error instanceof ApiClient.Failure failure && failure.status()==404 && api!=null){
            home();messageDialog("El contenido o espacio ya no está disponible. Se han retirado los datos de la conversación.");return true;
        }
        if(error instanceof ApiClient.Failure failure && failure.status()==401){var old=api;access("La sesión venció. Vuelve a entrar.");if(old!=null)old.clear();return true;}
        // An expired session rejects a mutating request at the CSRF filter (403)
        // before authentication can return 401. Probe identity off the FX thread.
        if(error instanceof ApiClient.Failure failure && failure.status()==403 && api!=null){
            var current=api;
            work(current::profile, ignored -> messageDialog(message(error)), probe -> {
                if(probe instanceof ApiClient.Failure denied && denied.status()==401)expired(probe);
                else messageDialog(message(error));
            });
            return true;
        }
        return false;
    }
    private void registration() {
        long epoch = scope.reset();
        root.setTop(null);
        root.setLeft(null);
        root.setBottom(null);
        var alias = new TextField();
        alias.setId("registerAlias");
        alias.setPromptText("Alias público (2 a 60 caracteres)");
        var login = new TextField();
        login.setId("registerLogin");
        login.setPromptText("Único: letras sin tilde, números, punto, guion o @");
        var password = new PasswordField();
        password.setId("registerPassword");
        password.setPromptText("Contraseña (mínimo 12 caracteres)");
        var confirmation = new PasswordField();
        confirmation.setId("registerConfirmation");
        confirmation.setPromptText("Repite la contraseña");
        var university = new TextField();
        university.setPromptText("Universidad declarada (opcional)");
        var career = new TextField();
        career.setPromptText("Carrera declarada (opcional)");
        var status = label("", "error");
        status.setId("registrationStatus");
        var submit = button("Crear cuenta", "primary");
        submit.setId("registerButton");
        var back = button("Volver al acceso", "secondary");
        back.setOnAction(event -> access(""));
        var fields = new VBox(10, label("Alias público", "field-label"), alias,
                label("Identificador de acceso", "field-label"), login,
                label("Contraseña", "field-label"), password, confirmation, university, career);
        var form = stack(label("Crear cuenta", "title"),
                label("La universidad y carrera son datos declarados, sin verificación institucional.", "muted"),
                fields, submit, back, status);
        form.setMaxWidth(540);
        var center = new StackPane(form);
        var scroll = new ScrollPane(center);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        submit.setOnAction(event -> {
            if (alias.getText().strip().length() < 2 || login.getText().isBlank() || !validPassword(password.getText())) {
                status.setText("Escribe un alias, un identificador y una contraseña de 12 caracteres o más (máximo 72 bytes).");
                return;
            }
            if (!password.getText().equals(confirmation.getText())) {
                status.setText("Las contraseñas no coinciden.");
                return;
            }
            final ApiClient attempt;
            try {
                attempt = new ApiClient();
            } catch (Exception invalidUrl) {
                status.setText("Revisa la dirección configurada del backend.");
                return;
            }
            String name = login.getText();
            String secret = password.getText();
            String publicAlias = alias.getText();
            String declaredUniversity = university.getText();
            String declaredCareer = career.getText();
            fields.setDisable(true);
            submit.setDisable(true);
            back.setDisable(true);
            status.setText("Creando la cuenta…");
            work(() -> {
                try {
                    attempt.register(name, secret, publicAlias, declaredUniversity, declaredCareer);
                    return true;
                } finally {
                    attempt.clear();
                }
            }, done -> {
                if (scope.current(epoch)) access("Cuenta creada. Ya puedes iniciar sesión.", name);
            }, error -> {
                if (!scope.current(epoch)) return;
                fields.setDisable(false);
                submit.setDisable(false);
                back.setDisable(false);
                if (error instanceof ApiClient.Failure failure && failure.status() == 409) {
                    status.setText("El identificador de acceso «" + name.strip() + "» ya tiene una cuenta. Cambia ese campo (el alias sí puede repetirse) "
                            + "o vuelve al acceso si la cuenta es tuya.");
                    login.requestFocus();
                } else {
                    password.clear();
                    confirmation.clear();
                    status.setText(message(error) + " Si la cuenta se creó antes de perder la conexión, puedes intentar acceder.");
                }
            });
        });
    }

    private void accountHeader() {
        var logout = button("Cerrar sesión", "secondary");
        logout.setId("logoutButton");
        logout.setOnAction(event -> logout());
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var top = new HBox(16, label(BRAND, "brand"), label(identity.alias(), "identity"), spacer);
        var profile=button("Mi perfil","secondary");profile.setOnAction(e->openProfile(api.accountId(),true));top.getChildren().add(profile);
        if (identity.studentId() != null) {
            var academic = button("Biblioteca académica", "secondary");
            academic.setOnAction(event -> {
                scope.reset();
                library(identity);
                loadLibrary();
            });
            top.getChildren().add(academic);
        }
        top.getChildren().add(logout);
        top.setPadding(new Insets(18, 24, 18, 24));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("topbar");
        root.setTop(top);
        root.setLeft(null);
        root.setBottom(null);
    }

    private void home() {
        long epoch = scope.reset();
        var current = api;
        accountHeader();
        var list = new VBox(14);
        list.setId("communityList");
        var status = label("Cargando tus comunidades…", "muted");
        status.setId("communityStatus");
        var refreshCommunities = button("Actualizar comunidades", "secondary");
        refreshCommunities.setDisable(true);
        refreshCommunities.setOnAction(event -> home());
        var create = button("Crear comunidad", "primary");
        create.setId("createCommunity");
        create.setOnAction(event -> createCommunity());
        var openList = new VBox(14);
        openList.setId("openCommunities");
        var content = stack(label("Mis comunidades", "title"), status, new HBox(12, create, refreshCommunities), list,
                label("Comunidades abiertas", "section-title"), openList);
        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        loadOpenCommunities(openList);
        work(current::communities, communities -> {
            if (!scope.current(epoch)) return;
            refreshCommunities.setDisable(false);
            if (communities.isEmpty()) {
                status.setText("Tu cuenta está lista. Todavía no perteneces a una comunidad. "
                        + "Crea la tuya, únete a una abierta o pide a un administrador que te agregue con tu identificador de acceso.");
                return;
            }
            status.setText("Elige una comunidad para leer y compartir con tu grupo.");
            for (var community : communities) {
                var enter = button("Entrar a la comunidad", "primary");
                enter.setOnAction(event -> openCommunity(community, ""));
                var card = stack(label(community.name(), "section-title"),
                        label(community.description(), "muted"), enter);
                card.getStyleClass().add("activity");
                list.getChildren().add(card);
            }
        }, error -> {
            if (!scope.current(epoch) || expired(error)) return;
            refreshCommunities.setDisable(false);
            status.setText(message(error));
        });
    }

    private void loadOpenCommunities(VBox list) {
        var current = api;
        work(current::openCommunities, communities -> {
            list.getChildren().clear();
            if (communities.isEmpty()) list.getChildren().add(label("No hay otras comunidades abiertas por ahora.", "muted"));
            for (var community : communities) {
                var join = button("Unirme", "primary");
                join.setId("join-" + community.id());
                join.setOnAction(event -> {
                    join.setDisable(true);
                    work(() -> current.joinCommunity(community.id()), joined -> openCommunity(joined, "Te uniste a la comunidad."),
                            error -> { if (!expired(error)) { join.setDisable(false); messageDialog(message(error)); } });
                });
                var card = stack(label(community.name(), "section-title"), label(community.description(), "muted"),
                        label("Reglas: " + community.rules(), "muted"), label("Integrantes: " + community.members(), "muted"), join);
                card.getStyleClass().add("activity");
                list.getChildren().add(card);
            }
        }, error -> { if (!expired(error)) list.getChildren().setAll(label(message(error), "error")); });
    }

    private void createCommunity() {
        scope.reset();
        var current = api;
        accountHeader();
        var name = new TextField(); name.setId("communityName"); name.setPromptText("3 a 100 caracteres");
        var description = new TextArea(); description.setId("communityDescription"); description.setPromptText("Opcional, hasta 1 000 caracteres");
        var rules = new TextArea("Respeto y participación constructiva."); rules.setId("communityRules");
        for (var area : new TextArea[]{description, rules}) { area.setWrapText(true); area.setPrefRowCount(3); }
        var open = new CheckBox("Abierta: cualquier cuenta puede encontrarla y unirse"); open.setId("communityOpen"); open.setSelected(true);
        var status = label("", "error"); status.setId("createStatus");
        var save = button("Crear comunidad", "primary"); save.setId("saveCommunity");
        var cancel = button("Cancelar", "secondary"); cancel.setOnAction(event -> home());
        save.setOnAction(event -> {
            String title = name.getText().strip(), about = description.getText().strip(), norms = rules.getText().strip();
            boolean isOpen = open.isSelected();
            if (title.length() < 3 || title.length() > 100 || about.length() > 1000 || norms.isEmpty() || norms.length() > 3000) {
                status.setText("Revisa el nombre (3–100 caracteres), la descripción (hasta 1 000) y las reglas (1–3 000).");
                return;
            }
            save.setDisable(true);
            work(() -> current.createCommunity(title, about, norms, isOpen), created -> openCommunity(created, "Comunidad creada. Eres su administrador."),
                    error -> { if (!expired(error)) { save.setDisable(false); status.setText(message(error)); } });
        });
        var scroll = new ScrollPane(stack(label("Crear comunidad", "title"), label("Nombre", "field-label"), name,
                label("Descripción", "field-label"), description, label("Reglas", "field-label"), rules, open, new HBox(12, save, cancel), status));
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
    }

    private void openCommunity(ApiClient.Community community, String notification) {
        openCommunity(community,notification,null);
    }
    private void openCommunity(ApiClient.Community community, String notification,String tagId) {
        if(!community.id().equals(discoveryCommunity)){discoveryCommunity=community.id();searchQuery="";sortOrder="recent";}
        activeTag=tagId;
        long epoch = scope.reset();
        var current = api;
        accountHeader();
        var back = button("Mis comunidades", "secondary");
        back.setOnAction(event -> home());
        var refreshPosts = button("Actualizar", "secondary");
        refreshPosts.setOnAction(event -> openCommunity(community, "",tagId));
        var feed = new VBox(14);
        feed.setId("postList");
        var status = label("Cargando publicaciones…", "muted");
        status.setId("postStatus");
        var notice = label(notification, "notice");
        notice.setManaged(!notification.isEmpty());
        var more = button("Más antiguas", "secondary");
        more.setId("olderPosts");
        var options = new MenuButton("Más opciones");options.setId("communityOptions");options.getStyleClass().add("secondary");
        var search=new TextField(searchQuery);search.setId("postSearch");search.setPromptText("Buscar título o contenido (máximo 200 caracteres)");
        var order=new ComboBox<String>();order.setId("postOrder");order.getItems().addAll("Recientes","Puntuación");order.setValue("score".equals(sortOrder)?"Puntuación":"Recientes");
        var delay=new javafx.animation.PauseTransition(javafx.util.Duration.millis(350));
        delay.setOnFinished(e->{if(!scope.current(epoch))return;searchQuery=search.getText().strip();
            if(searchQuery.codePointCount(0,searchQuery.length())>200){status.setText("La búsqueda admite hasta 200 caracteres.");return;}
            feed.getChildren().clear();loadPosts(community,feed,more,status,null,null,epoch,tagId,null);});
        search.textProperty().addListener((o,old,value)->{scope.select();more.setDisable(true);searchQuery=value.strip();delay.playFromStart();});
        order.setOnAction(e->{sortOrder="Puntuación".equals(order.getValue())?"score":"recent";feed.getChildren().clear();loadPosts(community,feed,more,status,null,null,epoch,tagId,null);});
        var report=button("Informe de la jornada","secondary");report.setId("dailyReport");
        report.setOnAction(e->openReport(community));
        if("ADMIN".equals(community.role())) {
            var admin=new MenuItem("Administrar comunidad");
            admin.setOnAction(e->openAdministration(community));options.getItems().add(admin);
        }
        var tagFilter=new ComboBox<ApiClient.Tag>();tagFilter.setId("tagFilter");
        tagFilter.setPromptText("Todas las etiquetas");
        var allTags=new ApiClient.Tag(null,"Todas las etiquetas",true);
        tagFilter.getItems().add(allTags);
        work(()->current.tags(community.id()),tags->{
            tagFilter.getItems().addAll(tags);
            tagFilter.setValue(tags.stream().filter(t->t.id().equals(tagId)).findFirst().orElse(allTags));
            tagFilter.setOnAction(e->openCommunity(community,"",tagFilter.getValue().id()));
        },error->{if(!expired(error))status.setText(message(error));});
        if ("MODERATOR".equals(community.role()) || "ADMIN".equals(community.role())) {
            var moderation = new MenuItem("Reportes y moderación");
            moderation.setOnAction(event -> openModeration(community));
            options.getItems().add(moderation);
        }
        var leave=new MenuItem("Salir de la comunidad");
        leave.setOnAction(e->{
            if(!confirm("Salir de la comunidad","Dejarás de ver "+community.name()+". Tus publicaciones se conservan. Si eres la última persona, la comunidad se archivará."
                    +" Si está cerrada, un administrador tendrá que volver a agregarte."))return;
            leave.setDisable(true);
            work(()->{current.leaveCommunity(community.id());return true;},ok->home(),error->{if(!expired(error)){leave.setDisable(false);messageDialog(message(error));}});
        });
        options.getItems().add(leave);
        // El formulario se abre solo al pedirlo, para que las publicaciones ocupen la ventana.
        var compose = button("Nueva publicación", "primary");
        compose.setId("newPost");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var content = stack(new HBox(12, back, spacer, compose, report, options), label(community.name(), "title"),
                label(community.rules(), "muted"), notice, status, feed, more);
        HBox.setHgrow(search,Priority.ALWAYS);content.getChildren().add(3,new HBox(10,search,tagFilter,order,refreshPosts));
        var academicContext=label("","muted");academicContext.setManaged(false);
        content.getChildren().add(2,academicContext);
        work(()->current.context(community.id()),context->{if(context!=null){academicContext.setText(context.subjectName()+" · "+context.termCode()+" · "+context.sectionCode());academicContext.setManaged(true);}},error->{if(!expired(error))status.setText(message(error));});
        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);

        var title = new TextField();
        title.setId("postTitle");
        title.setPromptText("Título de la duda (3 a 160 caracteres)");
        var body = new TextArea();
        body.setId("postBody");
        body.setPromptText("Explica tu duda (hasta 10 000 caracteres)");
        body.setWrapText(true);
        body.setPrefRowCount(3);
        var key = new SimpleObjectProperty<>(UUID.randomUUID());
        title.textProperty().addListener((observable, old, value) -> key.set(UUID.randomUUID()));
        body.textProperty().addListener((observable, old, value) -> key.set(UUID.randomUUID()));
        var publish = button("Publicar duda", "primary");
        publish.setId("publishButton");
        var discard = button("Cerrar", "secondary");
        discard.setOnAction(event -> root.setBottom(null)); // lo escrito se conserva hasta salir de la pantalla
        var publishStatus = label("", "error");
        publishStatus.setId("publishStatus");
        var composer = new VBox(8, title, body, new HBox(12, publish, discard, publishStatus));
        composer.setPadding(new Insets(14, 30, 18, 30));
        composer.getStyleClass().add("topbar");
        compose.setOnAction(event -> { root.setBottom(composer); title.requestFocus(); });
        publish.setOnAction(event -> {
            String requestedTitle = title.getText().strip();
            String requestedBody = body.getText().strip();
            int titleLength = requestedTitle.codePointCount(0, requestedTitle.length());
            if (titleLength < 3 || titleLength > 160 || requestedBody.isEmpty()
                    || requestedBody.codePointCount(0, requestedBody.length()) > 10000) {
                publishStatus.setText("Revisa el título (3–160 caracteres) y el contenido (1–10 000).");
                return;
            }
            UUID requestKey = key.get();
            title.setDisable(true);
            body.setDisable(true);
            publish.setDisable(true);
            publishStatus.setText("Publicando…");
            work(() -> current.createPost(community.id(), requestKey, requestedTitle, requestedBody,tagId), created -> {
                if (!scope.current(epoch)) return;
                searchQuery=""; // una búsqueda activa podría ocultar lo recién publicado
                openCommunity(community, "Publicación guardada.",tagId);
            }, error -> {
                if (!scope.current(epoch) || expired(error)) return;
                title.setDisable(false);
                body.setDisable(false);
                publish.setDisable(false);
                publishStatus.setText(message(error) + " Puedes reintentar sin cambiar el texto.");
            });
        });
        if(tagId!=null)publishStatus.setText("La publicación llevará la etiqueta seleccionada.");
        loadPosts(community, feed, more, status, null, null, epoch,tagId,null);
    }

    private void loadPosts(ApiClient.Community community, VBox feed, Button more, Label status,
                           String beforeTime, String beforeId, long epoch,String tagId,Long beforeScore) {
        var current = api;
        long request=scope.select();String query=searchQuery,ordering=sortOrder;
        more.setDisable(true);
        work(() -> current.posts(community.id(), beforeTime, beforeId,tagId,query,ordering,beforeScore), page -> {
            if (!scope.current(epoch,request)) return;
            if (beforeTime == null) feed.getChildren().clear();
            if (page.posts().isEmpty() && beforeTime == null) {
                status.setText(!query.isEmpty() ? "Ninguna publicación coincide con la búsqueda."
                        : tagId != null ? "Aún no hay publicaciones con esta etiqueta."
                        : "Aún no hay publicaciones. Puedes compartir la primera duda.");
            } else {
                status.setText("score".equals(ordering)?"Orden por puntuación actual; los votos pueden mover publicaciones entre páginas.":"Publicaciones de más recientes a más antiguas.");
            }
            var dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
            for (var post : page.posts()) feed.getChildren().add(postCard(community, post, epoch, dateFormat));
            while(feed.getChildren().size()>50)feed.getChildren().remove(0);
            more.setDisable(false);
            more.setVisible(page.nextBeforeTime() != null);
            more.setManaged(more.isVisible());
            more.setText("Más antiguas");
            more.setOnAction(event -> loadPosts(community, feed, more, status,
                    page.nextBeforeTime(), page.nextBeforeId(), epoch,tagId,page.nextBeforeScore()));
        }, error -> {
            if (!scope.current(epoch,request) || expired(error)) return;
            status.setText(message(error));
            more.setText("Reintentar carga");
            more.setDisable(false);
            more.setVisible(true);
            more.setManaged(true);
            more.setOnAction(event -> loadPosts(community, feed, more, status, beforeTime, beforeId, epoch,tagId,beforeScore));
        });
    }

    private VBox postCard(ApiClient.Community community, ApiClient.Post post, long epoch, DateTimeFormatter dateFormat) {
        var sessionApi = api;
        var card = new VBox(10);card.setId("post-"+post.id());
        card.getStyleClass().add("activity");
        card.getChildren().addAll(label(post.title(), "section-title"),
                new HBox(10, Avatar.draw(Avatar.decode(post.authorAvatar(), post.authorAccountId()), 44),
                        label(post.authorAlias() + " · " + dateFormat.format(Instant.parse(post.createdAt())), "muted")));
        if (post.body() != null && !post.body().isBlank()) card.getChildren().add(label(post.body(), "post-body"));
        if ("DELETED".equals(post.status())) card.getChildren().add(label("La publicación fue eliminada; las respuestas existentes se conservan.", "muted"));

        var actions = new HBox(8);
        var authorProfile=button("Perfil del autor","secondary");authorProfile.setOnAction(e->openProfile(post.authorAccountId(),post.authorAccountId().equals(sessionApi.accountId())));actions.getChildren().add(authorProfile);
        if("ACTIVE".equals(post.status())) {
            var score=label("Utilidad: "+post.score(),"muted");var own=new javafx.beans.property.SimpleIntegerProperty(post.myVote());
            var up=button(post.myVote()==1?"▲ Seleccionado":"▲ Útil","secondary");var down=button(post.myVote()==-1?"▼ Seleccionado":"▼ Menos útil","secondary");
            boolean self=post.authorAccountId().equals(sessionApi.accountId());up.setDisable(self);down.setDisable(self);
            java.util.function.IntConsumer send=value->{up.setDisable(true);down.setDisable(true);
                work(()->sessionApi.vote(community.id(),post.id(),value),result->{own.set(result.myVote());score.setText("Utilidad: "+result.score());
                    up.setText(own.get()==1?"▲ Seleccionado":"▲ Útil");down.setText(own.get()==-1?"▼ Seleccionado":"▼ Menos útil");up.setDisable(false);down.setDisable(false);
                },error->{if(!expired(error)){up.setDisable(false);down.setDisable(false);messageDialog(message(error));}});};
            up.setOnAction(e->send.accept(own.get()==1?0:1));down.setOnAction(e->send.accept(own.get()==-1?0:-1));
            actions.getChildren().addAll(up,score,down);
        }
        if (post.authorAccountId().equals(sessionApi.accountId()) && "ACTIVE".equals(post.status())) {
            var tag=button("Etiquetar","secondary");
            tag.setOnAction(e->work(()->sessionApi.tags(community.id()),tags->{
                var choices=new java.util.ArrayList<ApiClient.Tag>();choices.add(new ApiClient.Tag(null,"Sin etiquetas",true));choices.addAll(tags);
                var dialog=new ChoiceDialog<>(choices.getFirst(),choices);dialog.setTitle("Etiqueta de publicación");dialog.setHeaderText("Reemplazar etiquetas por la selección");
                themed(dialog).showAndWait().ifPresent(selected->work(()->{sessionApi.assignTag(community.id(),post.id(),selected.id());return true;},ok->reloadCommunity(community,epoch),error->{if(!expired(error))messageDialog(message(error));}));
            },error->{if(!expired(error))messageDialog(message(error));}));actions.getChildren().add(tag);
            var edit = button("Editar", "secondary"); edit.setOnAction(e -> editPost(community, post, epoch)); actions.getChildren().add(edit);
            var delete = button("Eliminar", "secondary"); delete.setOnAction(e -> deletePost(community, post, epoch)); actions.getChildren().add(delete);
        } else if ("ACTIVE".equals(post.status())) {
            var report = button("Reportar", "secondary"); report.setOnAction(e -> reportContent(community, "POST", post.id())); actions.getChildren().add(report);
        }
        card.getChildren().add(actions);

        var comments = new VBox(8);
        comments.setId("comments-" + post.id());
        comments.getChildren().add(label("Cargando comentarios…", "muted"));
        card.getChildren().add(comments);
        loadComments(community, post, comments, epoch);
        return card;
    }

    private void loadComments(ApiClient.Community community, ApiClient.Post post, VBox comments, long epoch) {
        var sessionApi = api;
        // Solo se recarga esta conversación: se conservan el filtro, la página y la posición del feed.
        Runnable reload = () -> { if (scope.current(epoch)) loadComments(community, post, comments, epoch); };
        work(() -> sessionApi.comments(community.id(), post.id()), rows -> {
            comments.getChildren().setAll(label("Comentarios", "field-label"));
            for (var comment : rows) comments.getChildren().add(commentCard(community, comment, reload));
            if (!"ACTIVE".equals(post.status())) return;
            var input = new TextField(); input.setId("commentInput-"+post.id());input.setPromptText("Escribe un comentario (hasta 5 000 caracteres)");
            var submit = button("Comentar", "primary");submit.setId("commentSubmit-"+post.id()); var state = label("", "error");
            submit.setOnAction(e -> {
                String body = input.getText().strip();
                if (body.isEmpty() || body.codePointCount(0, body.length()) > 5000) { state.setText("El comentario debe tener entre 1 y 5 000 caracteres."); return; }
                submit.setDisable(true); state.setText("Enviando…");
                work(() -> sessionApi.comment(community.id(), post.id(), body), created -> reload.run(),
                        error -> { if (!expired(error)) { submit.setDisable(false); state.setText(message(error)); } });
            });
            comments.getChildren().addAll(input, new HBox(8, submit, state));
        }, error -> { if (!expired(error)) comments.getChildren().setAll(label(message(error), "error")); });
    }

    private VBox commentCard(ApiClient.Community community, ApiClient.Comment comment, Runnable reload) {
        var sessionApi = api;
        var card = new VBox(6);card.setId("comment-"+comment.id()); card.getStyleClass().add("comment-card");
        card.getChildren().add(new HBox(8, Avatar.draw(Avatar.decode(comment.authorAvatar(), comment.authorAccountId()), 32), label(comment.authorAlias(), "muted")));
        card.getChildren().add(label(comment.body() == null ? "Comentario eliminado u ocultado." : comment.body(), "post-body"));
        if ("ACTIVE".equals(comment.status()) && comment.authorAccountId().equals(sessionApi.accountId())) {
            var edit = button("Editar comentario", "secondary");
            edit.setOnAction(e -> {
                var value = editText("Editar comentario", "Actualiza tu comentario", comment.body());
                if (value != null) work(() -> { sessionApi.editComment(community.id(), comment.id(), value); return true; }, ok -> reload.run(), err -> { if (!expired(err)) messageDialog(message(err)); });
            });
            var delete = button("Eliminar comentario", "secondary"); delete.setOnAction(e -> {
                if (confirm("Eliminar comentario", "Se borrará el texto y quedará el marcador.")) work(() -> { sessionApi.deleteComment(community.id(), comment.id()); return true; }, ok -> reload.run(), err -> { if (!expired(err)) messageDialog(message(err)); });
            });
            card.getChildren().add(new HBox(8, edit, delete));
        } else if ("ACTIVE".equals(comment.status())) {
            var report = button("Reportar comentario", "secondary"); report.setOnAction(e -> reportContent(community, "COMMENT", comment.id())); card.getChildren().add(report);
        }
        return card;
    }

    private void editPost(ApiClient.Community community, ApiClient.Post post, long epoch) {
        var sessionApi = api;
        var title = new TextInputDialog(post.title()); title.setTitle("Editar publicación"); title.setHeaderText("Nuevo título");
        themed(title).showAndWait().ifPresent(newTitle -> {
            String newBody = editText("Editar publicación", "Nuevo contenido", post.body());
            if (newBody != null) work(() -> { sessionApi.editPost(community.id(), post.id(), newTitle, newBody); return true; }, ok -> reloadCommunity(community, epoch), err -> { if (!expired(err)) messageDialog(message(err)); });
        });
    }

    private void deletePost(ApiClient.Community community, ApiClient.Post post, long epoch) {
        var sessionApi = api;
        if (confirm("Eliminar publicación", "Se borrará su texto. Los comentarios existentes quedarán bajo un marcador y no admitirán nuevas respuestas."))
            work(() -> { sessionApi.deletePost(community.id(), post.id()); return true; }, ok -> reloadCommunity(community, epoch), err -> { if (!expired(err)) messageDialog(message(err)); });
    }

    private void reportContent(ApiClient.Community community, String type, String id) {
        var sessionApi = api;
        var dialog = new TextInputDialog(); dialog.setTitle("Reportar contenido"); dialog.setHeaderText("Explica brevemente el motivo (3–1 000 caracteres)");
        themed(dialog).showAndWait().ifPresent(reason -> work(() -> { sessionApi.report(community.id(), type, id, reason); return true; }, ok -> messageDialog("Reporte enviado al equipo moderador."), err -> { if (!expired(err)) messageDialog(message(err)); }));
    }

    private void openReport(ApiClient.Community community) {
        scope.reset();var current=api;accountHeader();
        var back=button("Volver a la comunidad","secondary");back.setOnAction(e->openCommunity(community,""));
        var refreshReport=button("Actualizar informe","secondary");refreshReport.setOnAction(e->openReport(community));
        var status=label("Cargando informe…","muted");status.setId("reportSummary");
        var content=stack(new HBox(12,back,refreshReport),label("Informe de la jornada","title"),label(community.name(),"section-title"),status);
        var scroll=new ScrollPane(content);scroll.setFitToWidth(true);root.setCenter(scroll);
        work(()->current.report(community.id()),report->{
            long missing=report.quota()-report.produced();
            status.setText(missing<=0?"CUOTA CUMPLIDA. Buen trabajo, equipo.":(missing==1?"Falta 1 aporte":"Faltan "+missing+" aportes")+" para cumplir la cuota de hoy.");
            var bar=new ProgressBar(Math.min(1,(double)report.produced()/report.quota()));bar.setMaxWidth(Double.MAX_VALUE);
            bar.setAccessibleText("Cuota de energía: "+report.produced()+" de "+report.quota());
            content.getChildren().addAll(label("ENERGÍA "+report.produced()+" / "+report.quota(),"progress-number"),bar,
                    label("Cada publicación o comentario de hoy suma 1. La cuota es una por integrante ("+report.staff()+"), con un mínimo de 5.","muted"),
                    label("Personal destacado","section-title"),
                    label("El nivel depende de los votos útiles netos recibidos aquí: II con 3, III con 10, IV con 25 y V con 50.","muted"));
            for(var employee:report.ranking()){
                boolean me=employee.accountId().equals(current.accountId());
                var profile=button("Ver perfil","secondary");profile.setOnAction(e->openProfile(employee.accountId(),me));
                var spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);
                var row=new HBox(16,label("#"+employee.place(),"rank"),Avatar.draw(Avatar.decode(employee.avatar(),employee.accountId()),64),
                        new VBox(4,label(employee.alias()+(me?" (tú)":""),"activity-name"),
                                label("NIVEL "+new String[]{"I","II","III","IV","V"}[employee.level()-1]+" · Energía "+employee.energy(),"employee-level")),spacer,profile);
                row.setId("employee-"+employee.accountId());row.getStyleClass().add("activity");content.getChildren().add(row);
            }
        },error->{if(!expired(error))status.setText(message(error));});
    }
    private void changePassword() {
        scope.reset();var current=api;accountHeader();
        var old=new PasswordField();old.setId("currentPassword");old.setPromptText("Contraseña actual");
        var fresh=new PasswordField();fresh.setId("newPassword");fresh.setPromptText("Contraseña nueva (mínimo 12 caracteres)");
        var repeat=new PasswordField();repeat.setId("repeatPassword");repeat.setPromptText("Repite la contraseña nueva");
        var status=label("","error");status.setId("passwordStatus");
        var save=button("Cambiar contraseña","primary");save.setId("savePassword");
        var cancel=button("Cancelar","secondary");cancel.setOnAction(e->openProfile(current.accountId(),true));
        save.setOnAction(e->{
            String before=old.getText(),after=fresh.getText();
            if(!validPassword(after)){status.setText("La contraseña nueva necesita 12 caracteres o más (máximo 72 bytes).");return;}
            if(!after.equals(repeat.getText())){status.setText("Las contraseñas nuevas no coinciden.");return;}
            save.setDisable(true);
            work(()->{current.changePassword(before,after);return true;},ok->{openProfile(current.accountId(),true);messageDialog("Contraseña cambiada. Úsala la próxima vez que entres.");},error->{
                if(expired(error))return;
                save.setDisable(false);
                status.setText(error instanceof ApiClient.Failure failure&&failure.status()==400?"La contraseña actual no es correcta.":message(error));
            });
        });
        var form=stack(label("Cambiar contraseña","title"),label("Contraseña actual","field-label"),old,label("Contraseña nueva","field-label"),fresh,repeat,new HBox(12,save,cancel),status);
        form.setMaxWidth(540);
        root.setCenter(new StackPane(form));
    }
    private static boolean validPassword(String value) {
        return value.codePointCount(0,value.length())>=12&&value.getBytes(StandardCharsets.UTF_8).length<=72;
    }
    private void openProfile(String accountId,boolean own) {
        scope.reset();var current=api;accountHeader();var back=button("Mis comunidades","secondary");back.setOnAction(e->home());
        var status=label("Cargando perfil…","muted");status.setId("profileStatus");var content=stack(back,label("Perfil","title"),status);
        var refreshProfile=button("Actualizar perfil","secondary");refreshProfile.setId("refreshProfile");refreshProfile.setOnAction(e->openProfile(accountId,own));content.getChildren().add(1,refreshProfile);
        var scroll=new ScrollPane(content);scroll.setFitToWidth(true);root.setCenter(scroll);
        work(()->own?current.editableProfile():current.publicProfile(accountId),profile->{
            status.setText("Universidad y carrera declaradas; identidad institucional no verificada.");
            int[] avatar=Avatar.decode(profile.avatar(),accountId);content.getChildren().add(Avatar.draw(avatar,140));
            if(own){var credential=button("Editar credencial","secondary");credential.setId("editCredential");credential.setOnAction(e->editCredential(avatar));
                var security=button("Cambiar contraseña","secondary");security.setId("changePassword");security.setOnAction(e->changePassword());content.getChildren().add(new HBox(12,credential,security));}
            var alias=new TextField(profile.alias());alias.setId("profileAlias");var description=new TextArea(profile.description());description.setId("profileDescription");description.setWrapText(true);description.setPrefRowCount(3);
            var university=new TextField(profile.declaredUniversity());university.setId("profileUniversity");var career=new TextField(profile.declaredCareer());career.setId("profileCareer");
            if(own){content.getChildren().addAll(label("Alias (2–60 caracteres)","field-label"),alias,label("Descripción (hasta 300)","field-label"),description,
                label("Universidad declarada (opcional, hasta 120)","field-label"),university,label("Carrera declarada (opcional, hasta 120)","field-label"),career);
                var save=button("Guardar perfil","primary");save.setOnAction(e->{String a=alias.getText(),d=description.getText(),u=university.getText(),c=career.getText();save.setDisable(true);
                    work(()->{current.editProfile(a,d,u,c,profile.version());return current.profile();},updated->{identity=new ApiClient.Identity(identity.studentId(),updated.alias(),identity.universityName());openProfile(accountId,true);},error->{save.setDisable(false);if(!expired(error))status.setText(message(error));});});content.getChildren().add(save);
            }else content.getChildren().addAll(label(profile.alias(),"section-title"),label(profile.description(),"post-body"),label(profile.declaredUniversity()==null?"":profile.declaredUniversity(),"muted"),label(profile.declaredCareer()==null?"":profile.declaredCareer(),"muted"));
            var list=new VBox(10);var more=button("Más actividad","secondary");content.getChildren().addAll(label("Actividad visible para ti","section-title"),list,more);
            loadActivity(current,accountId,list,more,null,null);
        },error->{if(!expired(error))status.setText(message(error));});
    }
    private void editCredential(int[] saved) {
        scope.reset();var current=api;accountHeader();
        int[] choice=saved.clone();
        var portrait=new StackPane();portrait.setId("credentialPreview");
        var names=new Label[choice.length];
        Runnable show=()->{portrait.getChildren().setAll(Avatar.draw(choice,200));
            for(int i=0;i<names.length;i++)names[i].setText(Avatar.TRAITS[i].options()[choice[i]].name());};
        var controls=new VBox(8);
        for(int i=0;i<choice.length;i++){
            int trait=i,count=Avatar.TRAITS[i].options().length;String title=Avatar.TRAITS[i].title();
            names[i]=label("","credential-value");names[i].setId("trait-"+i);
            var previous=button("<","credential-button");previous.setAccessibleText(title+": anterior");
            previous.setOnAction(e->{choice[trait]=(choice[trait]+count-1)%count;show.run();});
            var next=button(">","credential-button");next.setId("next-"+i);next.setAccessibleText(title+": siguiente");
            next.setOnAction(e->{choice[trait]=(choice[trait]+1)%count;show.run();});
            controls.getChildren().addAll(label(title,"credential-label"),new HBox(8,previous,names[i],next));
        }
        var status=label("","error");
        var shuffle=button("GENERAR ALEATORIO","credential-button");
        shuffle.setOnAction(e->{System.arraycopy(Avatar.random(new java.util.Random()),0,choice,0,choice.length);show.run();});
        var save=button("GUARDAR CREDENCIAL","credential-button");save.getStyleClass().add("credential-primary");save.setId("saveCredential");
        save.setOnAction(e->{String code=Avatar.encode(choice);save.setDisable(true);
            work(()->{current.saveAvatar(code);return true;},ok->openProfile(current.accountId(),true),
                error->{if(!expired(error)){save.setDisable(false);status.setText(message(error));}});});
        var cancel=button("CANCELAR","credential-button");cancel.setOnAction(e->openProfile(current.accountId(),true));
        controls.getChildren().addAll(new FlowPane(8,8,shuffle,save,cancel),status);HBox.setHgrow(controls,Priority.ALWAYS);
        portrait.setAlignment(Pos.TOP_LEFT);portrait.setMinWidth(200);
        var card=new HBox(18,portrait,controls);card.getStyleClass().add("credential-card");
        var page=stack(label("MI CUENTA","credential-label"),label("Editar credencial","title"),card);page.getStyleClass().add("credential-page");
        var scroll=new ScrollPane(page);scroll.setFitToWidth(true);scroll.setFitToHeight(true);root.setCenter(scroll);
        show.run();
    }
    private void loadActivity(ApiClient current,String account,VBox list,Button more,String time,String id){
        more.setDisable(true);work(()->current.activity(account,time,id),page->{
            if(time==null)list.getChildren().clear();
            if(page.items().isEmpty()&&time==null)list.getChildren().add(label("No hay actividad visible.","muted"));
            for(var item:page.items())list.getChildren().add(stack(label(("COMMENT".equals(item.kind())?"Comentario · ":"Publicación · ")+item.title(),"field-label"),label(item.body(),"post-body")));
            while(list.getChildren().size()>50)list.getChildren().remove(0);
            more.setDisable(false);more.setVisible(page.nextBeforeTime()!=null);more.setManaged(more.isVisible());more.setText("Más actividad");
            more.setOnAction(e->loadActivity(current,account,list,more,page.nextBeforeTime(),page.nextBeforeId()));
        },error->{if(!expired(error)){more.setDisable(false);more.setText("Reintentar actividad");more.setOnAction(e->loadActivity(current,account,list,more,time,id));messageDialog(message(error));}});
    }

    private void openAdministration(ApiClient.Community community) {
        scope.reset();var current=api;accountHeader();
        var back=button("Mis comunidades","secondary");back.setOnAction(e->home());
        var status=label("Cargando administración…","muted");
        var content=stack(back,label("Administrar comunidad","title"),status);
        var scroll=new ScrollPane(content);scroll.setFitToWidth(true);root.setCenter(scroll);
        work(()->current.administration(community.id()),data->{
            status.setText("Los cambios se comprueban en el servidor. Conserva al menos un administrador.");
            var name=new TextField(data.community().name());name.setId("adminName");var description=new TextArea(data.community().description());description.setId("adminDescription");description.setPrefRowCount(2);
            var rules=new TextArea(data.community().rules());rules.setId("adminRules");rules.setWrapText(true);rules.setPrefRowCount(3);
            var offering=new TextField(data.offeringId());offering.setPromptText("ID de edición académica local (opcional)");
            var open=new CheckBox("Abierta: cualquier cuenta puede encontrarla y unirse");open.setId("adminOpen");open.setSelected(data.community().open());
            var save=button("Guardar datos y reglas","primary");
            save.setOnAction(e->{save.setDisable(true);work(()->{current.settings(community.id(),name.getText(),description.getText(),rules.getText(),data.community().version(),offering.getText(),open.isSelected());return true;},ok->home(),error->{save.setDisable(false);if(!expired(error))status.setText(message(error));});});
            content.getChildren().addAll(label("Nombre","field-label"),name,label("Descripción","field-label"),description,
                    label("Reglas","field-label"),rules,label("Vínculo académico opcional","field-label"),offering,open,save);
            var members=new ListView<ApiClient.Member>();members.setId("adminMembers");members.setPrefHeight(220);
            members.getItems().setAll(data.members());members.setCellFactory(list->new ListCell<>(){
                @Override protected void updateItem(ApiClient.Member item,boolean empty){super.updateItem(item,empty);setText(empty||item==null?null:item.alias()+" · "+spanish(item.role())+" · "+spanish(item.state()));setGraphic(null);}
            });
            var login=new TextField();login.setPromptText("Login existente para incorporar una cuenta");
            var role=new ComboBox<String>();role.setId("memberRole");role.getItems().addAll("MEMBER","MODERATOR","ADMIN");role.setValue("MEMBER");spanish(role);
            var state=new ComboBox<String>();state.setId("memberState");state.getItems().addAll("ACTIVE","REMOVED","SUSPENDED");state.setValue("ACTIVE");spanish(state);
            members.getSelectionModel().selectedItemProperty().addListener((o,old,value)->{if(value!=null){login.clear();role.setValue(value.role());state.setValue(value.state());}});
            login.textProperty().addListener((o,old,value)->{if(!value.isBlank())members.getSelectionModel().clearSelection();});
            var apply=button("Guardar membresía y rol","primary");
            apply.setOnAction(e->{var selected=members.getSelectionModel().getSelectedItem();String account=selected==null?null:selected.accountId();String identifier=selected==null?login.getText().strip():null;
                if(account==null&&identifier.isBlank()){status.setText("Selecciona un miembro o introduce su login.");return;}
                String requestedRole=role.getValue(),requestedState=state.getValue();apply.setDisable(true);
                work(()->{current.member(community.id(),account,identifier,requestedRole,requestedState);return true;},ok->home(),error->{apply.setDisable(false);if(!expired(error))status.setText(message(error));});
            });
            content.getChildren().addAll(label("Miembros y roles","section-title"),members,login,new HBox(8,role,state,apply));
            var tags=new ComboBox<ApiClient.Tag>();tags.setId("adminTags");tags.getItems().setAll(data.tags());tags.setPromptText("Etiqueta existente");
            var tagName=new TextField();tagName.setId("tagName");tagName.setPromptText("Nombre de etiqueta (1–40 caracteres)");
            var active=new CheckBox("Disponible");active.setId("tagActive");active.setSelected(true);
            tags.setOnAction(e->{var t=tags.getValue();if(t!=null){tagName.setText(t.name());active.setSelected(t.active());}});
            var fresh=button("Nueva etiqueta","secondary");fresh.setOnAction(e->{tags.setValue(null);tagName.clear();active.setSelected(true);});
            var saveTag=button("Guardar etiqueta","primary");saveTag.setOnAction(e->{var selected=tags.getValue();String id=selected==null?null:selected.id(),text=tagName.getText();boolean enabled=active.isSelected();saveTag.setDisable(true);
                work(()->{current.tag(community.id(),id,text,enabled);return true;},ok->openAdministration(community),error->{saveTag.setDisable(false);if(!expired(error))status.setText(message(error));});
            });
            content.getChildren().addAll(label("Etiquetas","section-title"),tags,tagName,new HBox(8,active,fresh,saveTag));
        },error->{if(!expired(error))status.setText(message(error));});
    }

    private void openModeration(ApiClient.Community community) {
        openModeration(community,"OPEN","");
    }
    private void openModeration(ApiClient.Community community,String state,String notice) {
        long epoch = scope.reset(); var current = api; accountHeader();
        var back = button("Volver a la comunidad", "secondary"); back.setOnAction(e -> openCommunity(community, ""));
        var filter=new ComboBox<String>();filter.setId("reportState");filter.getItems().setAll("OPEN","RESOLVED","DISMISSED");filter.setValue(state);spanish(filter);
        filter.setOnAction(e->openModeration(community,filter.getValue(),""));
        var refresh=button("Actualizar reportes","secondary");refresh.setId("refreshReports");refresh.setOnAction(e->openModeration(community,state,""));
        var list = new VBox(12);list.setId("reportList"); var status = label("Cargando reportes…", "muted");status.setId("reportStatus");
        var more=button("Cargar más reportes","secondary");more.setId("olderReports");
        root.setBottom(null);
        var scroll=new ScrollPane(stack(back, label("Reportes de la comunidad", "title"),new HBox(8,label("Estado del reporte","muted"),filter,refresh),label(notice,"notice"), status, list,more));
        scroll.setFitToWidth(true);root.setCenter(scroll);
        class Queue {
            String beforeTime,beforeId;boolean busy,hasMore=true;
            final java.util.Set<String> loaded=new java.util.HashSet<>();
            void load(){
                if(busy||!hasMore||!scope.current(epoch))return;
                busy=true;more.setDisable(true);status.setText("Cargando reportes…");
                work(()->current.reportPage(community.id(),state,beforeTime,beforeId),page->{
                    if(!scope.current(epoch))return;
                    for(var report:page.items())if(loaded.add(report.id()))append(report);
                    beforeTime=page.nextTime();beforeId=page.nextId();hasMore=page.hasMore();busy=false;more.setDisable(!hasMore);
                    status.setText(list.getChildren().isEmpty()?(state.equals("OPEN")?"No hay reportes pendientes.":"No hay reportes en este estado."):"Los reportes y las acciones quedan registrados.");
                },error->{busy=false;if(expired(error))return;more.setDisable(false);status.setText(message(error));});
            }
            void append(ApiClient.Report report){
                var card = stack(label("Reportado por " + report.reporterAlias(), "section-title"),
                        label(report.reason(), "muted"),label("Estado: "+spanish(report.status()),"muted"),label("Estado del contenido: "+spanish(report.contentStatus()),"muted"), label("Autor: " + report.contentAuthorAlias(), "muted"),
                        label(report.content() == null ? "Contenido ya eliminado u oculto." : report.content(), "post-body"));
                card.setId("report-"+report.id());
                if("OPEN".equals(report.status())){
                    var hide = button("Ocultar y resolver", "primary");hide.setId("hideReport-"+report.id());
                    var dismiss = button("Descartar reporte", "secondary");dismiss.setId("dismissReport-"+report.id());
                    var actions=new HBox(8,hide,dismiss);
                    Consumer<Boolean> resolve=hideContent->{
                        // Keep the same decision and note available for a safe retry after an uncertain response.
                        actions.setDisable(true);
                        work(()->{if(hideContent)current.hideReported(community.id(),report.id(),"Contenido ocultado tras revisar el reporte.");
                            else current.resolveReport(community.id(),report.id(),"DISMISSED","Revisado por el moderador; no se requiere ocultación.");return true;
                        },ok->openModeration(community,state,""),error->{
                            if(expired(error))return;
                            if(error instanceof ApiClient.Failure failure&&failure.status()==409){
                                openModeration(community,state,"Otro moderador ya resolvió este reporte. Se actualizaron los reportes.");
                            }else{actions.setDisable(false);status.setText(message(error));}
                        });
                    };
                    hide.setOnAction(e->resolve.accept(true));dismiss.setOnAction(e->resolve.accept(false));card.getChildren().add(actions);
                }
                card.getStyleClass().add("activity"); list.getChildren().add(card);
            }
        }
        var queue=new Queue();more.setOnAction(e->queue.load());queue.load();
    }

    private static String spanish(String code) {
        return switch (code) {
            case "OPEN" -> "Pendiente"; case "RESOLVED" -> "Resuelto"; case "DISMISSED" -> "Descartado";
            case "ACTIVE" -> "Activo"; case "HIDDEN" -> "Oculto"; case "DELETED" -> "Eliminado";
            case "REMOVED" -> "Retirado"; case "SUSPENDED" -> "Suspendido";
            case "MEMBER" -> "Miembro"; case "MODERATOR" -> "Moderador"; case "ADMIN" -> "Administrador";
            default -> code;
        };
    }
    /** Traduce lo que se muestra; el valor seleccionado sigue siendo el código que espera el servidor. */
    private static void spanish(ComboBox<String> box) {
        box.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) { return code == null ? "" : spanish(code); }
            @Override public String fromString(String text) { return text; }
        });
    }
    private <D extends Dialog<?>> D themed(D dialog) {
        dialog.initOwner(stage);
        dialog.getDialogPane().getStylesheets().setAll(stage.getScene().getStylesheets());
        return dialog;
    }
    private void reloadCommunity(ApiClient.Community community, long expected) {
        if (scope.current(expected)) openCommunity(community, "Cambios guardados.",activeTag);
    }
    private boolean confirm(String title, String message) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title); alert.setHeaderText(null); return themed(alert).showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }
    private void messageDialog(String message) { var alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK); alert.setTitle(BRAND); alert.setHeaderText(null); themed(alert).showAndWait(); }
    private String editText(String title, String prompt, String original) {
        var dialog = new Dialog<String>(); dialog.setTitle(title); dialog.setHeaderText(prompt);
        var save = new ButtonType("Guardar", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        var text = new TextArea(original); text.setWrapText(true); text.setPrefRowCount(8);
        dialog.getDialogPane().setContent(text);
        dialog.setResultConverter(button -> button == save ? text.getText() : null);
        return themed(dialog).showAndWait().orElse(null);
    }

    private String message(Throwable error) {
        if (error instanceof ApiClient.Failure failure) {
            return switch (failure.status()) {
                case 400 -> "Revisa los datos y los límites de longitud.";
                case 403 -> "No se pudo validar la solicitud. Cierra sesión y vuelve a entrar.";
                case 404 -> "No tienes acceso a este espacio o tu permiso ha cambiado. Vuelve a Mis comunidades.";
                case 409 -> switch(failure.code()==null?"":failure.code()) {
                    case "last_administrator" -> "Debe quedar al menos un administrador activo. Asigna otro antes de salir o de retirar este rol.";
                    case "stale_community" -> "Otro administrador actualizó la comunidad. Vuelve a abrirla para cargar la versión actual.";
                    case "stale_profile" -> "El perfil cambió en otra ventana. Vuelve a abrir Mi perfil para cargar la versión actual.";
                    case "tag_name_conflict" -> "Ya existe una etiqueta con ese nombre, incluso si está retirada.";
                    case "report_already_open" -> "Ya tienes un reporte pendiente para este contenido.";
                    default -> "La solicitud entra en conflicto con un cambio o envío anterior.";
                };
                default -> "El servidor no pudo completar la solicitud. Intenta nuevamente.";
            };
        }
        return "No se pudo confirmar la respuesta. Comprueba la conexión y que el backend siga encendido.";
    }

    private void logout() {
        var previous = api;
        access("Sesión cerrada.");
        long epoch = scope.generation();
        work(() -> { previous.logout(); return true; }, ignored -> {}, error -> {
            if (scope.current(epoch)) accessError("Sesión local cerrada. No se pudo confirmar la salida en el servidor.");
        });
    }

    private void closeWindow() {
        if (closing) return;
        closing = true;
        scope.reset();
        var previous = api;
        api = null;
        identity = null;
        root.setTop(null);
        root.setLeft(null);
        root.setBottom(null);
        root.setCenter(label("Cerrando sesión…", "title"));
        root.setDisable(true);
        if (previous == null) {
            workers.shutdownNow();
            stage.close();
            return;
        }
        workers.submit(() -> {
            try { previous.logout(); } catch (Exception error) { previous.clear(); }
            finally {
                Platform.runLater(() -> {
                    workers.shutdownNow();
                    stage.close();
                });
            }
        });
    }
    private <T> void work(Callable<T> operation,Consumer<T> success,Consumer<Throwable> failure) {
        long expected = scope.generation();
        workers.submit(()->{try{T result=operation.call();Platform.runLater(()->{if(scope.current(expected))success.accept(result);});}
            catch(Exception error){Platform.runLater(()->{if(scope.current(expected))failure.accept(error);});}});
    }
}
