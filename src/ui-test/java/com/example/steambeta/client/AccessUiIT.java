package com.example.steambeta.client;

import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import static org.junit.jupiter.api.Assertions.*;

/** Compatibility gate; no database, network, credentials or native clipboard. */
class AccessUiIT extends ApplicationTest {
    @Override public void start(Stage stage) { new AcademicWindow(stage).open(); }
    @Test void accessViewOpensAndRejectsEmptyLoginHeadlessly() {
        assertNotNull(lookup("#loginIdentifier").query());
        clickOn("#loginButton");
        assertEquals("Escribe tu identificador y contraseña.",lookup("#accessStatus").queryAs(Label.class).getText());
    }
}
