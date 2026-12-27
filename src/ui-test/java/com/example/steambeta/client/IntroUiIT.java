package com.example.steambeta.client;

import com.example.steambeta.HelloApplication;
import java.util.concurrent.TimeUnit;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;
import static org.junit.jupiter.api.Assertions.*;

/** Sin base de datos ni red: solo la bienvenida y su paso al acceso. */
class IntroUiIT extends ApplicationTest {
    private Stage window;
    @Override public void start(Stage stage) { window = stage; new HelloApplication().start(stage); }
    private Node find(String selector) { return window.getScene().getRoot().lookup(selector); }
    private void until(java.util.concurrent.Callable<Boolean> condition) throws Exception { WaitForAsyncUtils.waitFor(6, TimeUnit.SECONDS, condition); }

    @Test void clickGrowsTheTreeAndRevealsAnEnabledLogin() throws Exception {
        assertTrue(find("#loginIdentifier").isDisabled(), "El acceso no debe recibir texto detrás de la intro");
        clickOn("#intro");
        until(() -> find("#intro") == null);
        assertFalse(find("#loginIdentifier").isDisabled());
        until(() -> find("#loginIdentifier").isFocused());
        clickOn("#replayIntro");
        assertNotNull(find("#intro"));
        long started = System.nanoTime();
        push(KeyCode.SPACE).push(KeyCode.SPACE);
        until(() -> find("#intro") == null);
        assertTrue(System.nanoTime() - started < 1_600_000_000L, "La segunda pulsación salta la animación");
        until(() -> find("#loginIdentifier").isFocused());
    }
}
