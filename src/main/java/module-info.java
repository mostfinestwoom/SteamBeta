module com.example.steambeta {
    requires javafx.controls;
    requires java.net.http;
    requires com.google.gson;
    opens com.example.steambeta.client to com.google.gson;

    exports com.example.steambeta;
}
