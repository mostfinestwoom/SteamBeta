package com.example.steambeta.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javafx.animation.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import javafx.util.Duration;

/**
 * Pantalla de bienvenida dibujada por código. Un clic hace crecer el árbol; otro clic salta la animación.
 * El trazo "se dibuja" con un guion tan largo como la curva: al reducir su desplazamiento a cero, aparece.
 */
final class Intro extends StackPane {
    // ===== Textos editables =====
    static final String TITLE = "STEAMBETA";
    static final String MOTTO = "FACE THE FEAR, BUILD THE FUTURE";
    static final String PROMPT = "[ HAZ CLIC PARA INICIAR ]";
    // ============================
    private static final Color PALE = Color.web("#FEF08A"), AMBER = Color.web("#F59E0B");
    /** Duración en ms del tronco y de cada nivel de ramas: 600 + 4 x 270 = 1.68 s. */
    private static final double TRUNK = 600, LEVEL = 270;
    private static final int LEVELS = 4;

    private final Pane tree = new Pane();
    private final Label prompt = new Label(PROMPT);
    private final Animation blink;
    private final Runnable reveal, finished;
    private Timeline growth;
    private boolean leaving;

    /** reveal se ejecuta al empezar el desvanecimiento; finished, cuando la intro ya no se ve. */
    Intro(Runnable reveal, Runnable finished) {
        this.reveal = reveal;
        this.finished = finished;
        setId("intro");
        getStyleClass().add("intro-screen");
        setFocusTraversable(true);
        setAccessibleText(TITLE + ". Haz clic o pulsa una tecla para iniciar.");
        var title = new Label(TITLE);
        title.getStyleClass().add("intro-title");
        var motto = new Label(MOTTO);
        motto.getStyleClass().add("intro-motto");
        var identity = new HBox(22, emblem(92), new VBox(2, title, motto));
        identity.setAlignment(Pos.CENTER_LEFT);
        prompt.getStyleClass().add("intro-prompt");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        prompt.setMinWidth(Region.USE_PREF_SIZE);
        var footer = new HBox(20, identity, spacer, prompt);
        footer.setAlignment(Pos.BOTTOM_LEFT);
        footer.setPadding(new Insets(0, 44, 112, 44));
        var layout = new BorderPane();
        layout.setBottom(footer);
        tree.setMouseTransparent(true);
        getChildren().addAll(tree, layout);
        // El tamaño del árbol no debe agrandar la ventana, y lo que sobresale no debe verse fuera de ella.
        tree.setManaged(false);
        var clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        var fade = new FadeTransition(Duration.millis(900), prompt);
        fade.setFromValue(1);
        fade.setToValue(0.25);
        fade.setAutoReverse(true);
        fade.setCycleCount(Animation.INDEFINITE);
        blink = fade;
        blink.play();
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> advance());
        addEventHandler(KeyEvent.KEY_PRESSED, event -> { event.consume(); advance(); });
    }

    private void advance() {
        if (growth != null) { leave(); return; }
        blink.stop();
        prompt.setVisible(false);
        growth = new Timeline();
        grow(getWidth(), getHeight());
        growth.setOnFinished(event -> leave());
        growth.play();
    }

    private void leave() {
        if (leaving) return;
        leaving = true;
        growth.stop();
        reveal.run();
        var fade = new FadeTransition(Duration.millis(450), this);
        fade.setToValue(0);
        var zoom = new ScaleTransition(Duration.millis(450), this);
        zoom.setToX(1.08);
        zoom.setToY(1.08);
        var exit = new ParallelTransition(fade, zoom);
        exit.setOnFinished(event -> finished.run());
        exit.play();
    }

    /** El tronco pasa bajo el título, sube en diagonal y se abre en ramas en la mitad superior derecha. */
    private void grow(double width, double height) {
        // Semilla fija: el árbol es siempre el mismo, así se puede probar y retocar.
        var random = new Random(7);
        double x = width * 0.60, y = height * 0.50;
        stroke(new CubicCurve(0, height - 30, width * 0.46, height - 30, width * 0.52, height * 0.80, x, y), 4.5, 0, TRUNK);
        double reach = Math.hypot(width, height) * 0.125;
        double[] angles = {-78, -52, -27, -4};
        for (int i = 0; i < angles.length; i++) branch(x, y, angles[i], reach, 1, TRUNK + i * 25, random);
    }

    private void branch(double x, double y, double angle, double length, int level, double start, Random random) {
        double radians = Math.toRadians(angle), bend = Math.toRadians(angle + (random.nextDouble() - 0.5) * 34);
        double endX = x + Math.cos(radians) * length, endY = y + Math.sin(radians) * length;
        // Los niveles acaban a tiempo aunque sus ramas salgan escalonadas.
        double duration = LEVEL - 25 * (LEVELS - 1) / (double) LEVELS;
        stroke(new QuadCurve(x, y, x + Math.cos(bend) * length * 0.55, y + Math.sin(bend) * length * 0.55, endX, endY),
                3.4 / level, start, duration);
        if (level == LEVELS || (level > 1 && random.nextInt(5) == 0)) { node(endX, endY, start + duration, level); return; }
        for (int side : new int[]{-1, 1})
            branch(endX, endY, angle + side * (14 + random.nextInt(20)), length * (0.62 + random.nextDouble() * 0.18),
                    level + 1, start + duration, random);
    }

    private void stroke(Shape line, double width, double start, double duration) {
        // Resplandor: el mismo trazo, más ancho y translúcido. Cuesta mucho menos que un desenfoque a pantalla completa.
        double length = length(line);
        for (double[] layer : new double[][]{{width * 4.5, 0.13}, {width * 2.2, 0.28}, {width, 1}}) {
            Shape copy = layer[1] == 1 ? line : copy(line);
            copy.setFill(null);
            copy.setStroke(layer[1] == 1 ? PALE : AMBER);
            copy.setOpacity(layer[1]);
            copy.setStrokeWidth(layer[0]);
            copy.setStrokeLineCap(StrokeLineCap.BUTT);
            copy.getStrokeDashArray().addAll(length, length);
            copy.setStrokeDashOffset(length);
            growth.getKeyFrames().addAll(
                    new KeyFrame(Duration.millis(start), new KeyValue(copy.strokeDashOffsetProperty(), length)),
                    new KeyFrame(Duration.millis(start + duration), new KeyValue(copy.strokeDashOffsetProperty(), 0, Interpolator.EASE_OUT)));
            tree.getChildren().add(copy);
        }
    }

    private void node(double x, double y, double lit, int level) {
        var halo = new Circle(x, y, 0, AMBER);
        halo.setOpacity(0.3);
        var core = new Circle(x, y, 0, PALE);
        double radius = level == LEVELS ? 2.6 : 3.8;
        for (var circle : List.of(halo, core))
            growth.getKeyFrames().addAll(
                    new KeyFrame(Duration.millis(lit), new KeyValue(circle.radiusProperty(), 0)),
                    new KeyFrame(Duration.millis(lit + 90), new KeyValue(circle.radiusProperty(), circle == halo ? radius * 2.8 : radius)));
        tree.getChildren().addAll(halo, core);
    }

    private static Shape copy(Shape line) {
        if (line instanceof CubicCurve c)
            return new CubicCurve(c.getStartX(), c.getStartY(), c.getControlX1(), c.getControlY1(), c.getControlX2(), c.getControlY2(), c.getEndX(), c.getEndY());
        var q = (QuadCurve) line;
        return new QuadCurve(q.getStartX(), q.getStartY(), q.getControlX(), q.getControlY(), q.getEndX(), q.getEndY());
    }

    /** La suma de los lados del polígono de control nunca es menor que la curva: basta para ocultarla entera. */
    static double length(Shape line) {
        double[] p = line instanceof CubicCurve c
                ? new double[]{c.getStartX(), c.getStartY(), c.getControlX1(), c.getControlY1(), c.getControlX2(), c.getControlY2(), c.getEndX(), c.getEndY()}
                : line instanceof QuadCurve q ? new double[]{q.getStartX(), q.getStartY(), q.getControlX(), q.getControlY(), q.getEndX(), q.getEndY()}
                : new double[0];
        double total = 0;
        for (int i = 2; i < p.length; i += 2) total += Math.hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]);
        return total;
    }

    /** Emblema: árbol de conocimiento dentro de un hexágono, en un lienzo de 100x100. */
    static Pane emblem(double size) {
        var lines = new ArrayList<Shape>();
        for (String path : List.of("M50,3 L91,26 L91,74 L50,97 L9,74 L9,26 Z",
                "M50,97 L50,52 M50,72 L30,56 L30,42 M50,72 L70,56 L70,42 M50,52 L38,34 M50,52 L62,34 M50,52 L50,24")) {
            var line = new SVGPath();
            line.setContent(path);
            line.setFill(null);
            line.setStroke(lines.isEmpty() ? AMBER : PALE);
            line.setStrokeWidth(lines.isEmpty() ? 3 : 2.6);
            lines.add(line);
        }
        for (double[] at : new double[][]{{30, 40}, {38, 32}, {50, 22}, {62, 32}, {70, 40}}) lines.add(new Circle(at[0], at[1], 4, PALE));
        var art = new Group();
        art.getChildren().addAll(lines);
        art.getTransforms().add(new javafx.scene.transform.Scale(size / 100, size / 100));
        var frame = new Pane(art);
        frame.setMinSize(size, size);
        frame.setMaxSize(size, size);
        return frame;
    }
}
