package com.example.steambeta.client;

import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.scene.Group;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;

/**
 * Avatar dibujado por código en un lienzo de 200x200, por capas de atrás hacia delante.
 * Se guarda como seis índices ("3-0-0-0-1-0"), así que las opciones nuevas se añaden siempre al final (máximo 10).
 */
final class Avatar {
    record Option(String name, String... data) {}
    record Trait(String title, Option... options) {}
    private static final String INK = "#0A0A0A", AMBER = "#F59E0B";
    /** Cabello: capa trasera y flequillo. Expresión: ojo izquierdo, cejas e iris (y, alto). El ojo derecho es su reflejo. */
    static final Trait[] TRAITS = {
        new Trait("Cabello",
            new Option("HAIR-01 · Corto", "M48,92 L46,58 L70,30 L130,30 L154,58 L152,92 Z",
                "M46,88 L48,54 L68,30 L100,22 L134,30 L152,54 L154,88 L144,70 L58,70 Z"),
            new Option("HAIR-02 · Largo", "M44,60 L66,28 L134,28 L156,60 L166,180 L140,190 L60,190 L34,180 Z",
                "M46,96 L48,54 L68,28 L100,20 L134,28 L152,54 L154,96 L142,66 L112,58 L96,78 L88,60 L60,70 Z"),
            new Option("HAIR-03 · Coleta", "M136,34 L172,30 L190,62 L182,128 L164,150 L160,96 L146,66 Z",
                "M46,92 L48,54 L70,28 L104,20 L138,30 L154,58 L154,90 L140,62 L104,52 L62,72 Z"),
            new Option("HAIR-04 · Bob", "M42,66 L66,28 L134,28 L158,66 L168,138 L142,150 L58,150 L32,138 Z",
                "M44,88 L50,48 L70,26 L104,20 L138,32 L154,56 L156,88 L140,70 L118,54 L110,72 L92,56 L82,70 L64,62 L52,88 Z"),
            new Option("HAIR-05 · Puntas", "M50,90 L30,84 L44,66 L30,48 L54,46 L56,22 L78,32 L98,10 L114,30 L142,18 L144,42 L170,48 L156,66 L170,84 L150,90 Z",
                "M48,86 L50,52 L74,30 L126,30 L150,52 L152,86 L138,64 L126,82 L112,62 L98,84 L84,62 L70,80 L60,64 Z"),
            new Option("HAIR-06 · Ondulado", "M48,50 Q100,2 152,50 Q174,70 158,92 Q178,114 158,134 Q166,156 142,160 L58,160 Q34,156 42,134 Q22,114 42,92 Q26,70 48,50 Z",
                "M46,90 Q40,60 56,46 Q66,22 100,20 Q134,22 144,46 Q160,60 154,90 Q142,82 142,66 Q126,76 114,60 Q100,78 86,60 Q74,76 58,66 Q58,82 46,90 Z")),
        new Trait("Expresión",
            new Option("Analítica", "M61,92 L91,92 L86,112 L66,112 Z", "M64,84 L90,84 M110,84 L136,84", "95", "13"),
            new Option("Neutra", "M62,88 L90,88 L90,112 L62,112 Z", "M66,80 L88,80 M112,80 L134,80", "93", "15"),
            new Option("Determinada", "M61,90 L91,97 L87,113 L66,113 Z", "M62,79 L92,90 M108,90 L138,79", "98", "12"),
            new Option("Cansada", "M62,99 L91,99 L87,111 L66,111 Z M66,118 L86,118", "M62,90 L88,83 M112,83 L138,90", "100", "9"),
            new Option("Alerta", "M60,84 L92,84 L89,114 L63,114 Z", "M64,72 L88,74 M112,74 L136,72", "94", "9")),
        new Trait("Boca", new Option("Neutra", "M90,130 L110,130"), new Option("Sonrisa", "M86,126 Q100,138 114,126"),
            new Option("Seria", "M88,133 Q100,126 112,133"), new Option("Sorpresa", "M94,130 Q100,120 106,130 Q100,140 94,130 Z")),
        new Trait("Color del cabello", new Option("Platino", "#E8E8E8"), new Option("Carbón", "#34343C"), new Option("Carmesí", "#A3283A"),
            new Option("Ámbar", "#D99A2B"), new Option("Cobalto", "#2F5FB3"), new Option("Castaño", "#6B4226")),
        new Trait("Color del iris", new Option("Carbón", "#26262C"), new Option("Ámbar", "#D98E04"), new Option("Esmeralda", "#0E9F6E"),
            new Option("Carmesí", "#C81E3A"), new Option("Cian", "#0891B2")),
        new Trait("Departamento", new Option("Sistemas", AMBER), new Option("Control", "#EA580C"), new Option("Información", "#8B5CF6"),
            new Option("Seguridad", "#16A34A"), new Option("Bienestar", "#38BDF8"))
    };

    private Avatar() {}

    static int[] random(Random source) {
        return IntStream.range(0, TRAITS.length).map(i -> source.nextInt(TRAITS[i].options().length)).toArray();
    }
    static String encode(int[] choice) {
        return IntStream.of(choice).mapToObj(Integer::toString).collect(Collectors.joining("-"));
    }
    /** Quien aún no ha creado su credencial recibe una estable, derivada de su cuenta. */
    static int[] decode(String code, String accountId) {
        if (code == null || !code.matches("[0-9](-[0-9]){5}")) return random(new Random(accountId.hashCode()));
        int[] choice = IntStream.of(code.chars().filter(Character::isDigit).map(c -> c - '0').toArray()).toArray();
        // Un cliente antiguo puede recibir una opción que todavía no conoce.
        for (int i = 0; i < choice.length; i++) if (choice[i] >= TRAITS[i].options().length) choice[i] = 0;
        return choice;
    }

    static Pane draw(int[] choice, double size) {
        String[] hair = data(choice, 0), face = data(choice, 1);
        String hairColor = data(choice, 3)[0], iris = data(choice, 4)[0];
        var art = new Group(
            shape("M0,0 H200 V200 H0 Z", "#161616", null, 0),
            shape("M20,0 V200 M40,0 V200 M60,0 V200 M80,0 V200 M100,0 V200 M120,0 V200 M140,0 V200 M160,0 V200 M180,0 V200 "
                + "M0,20 H200 M0,40 H200 M0,60 H200 M0,80 H200 M0,100 H200 M0,120 H200 M0,140 H200 M0,160 H200 M0,180 H200", null, "#333333", 1),
            shape(hair[0], hairColor, INK, 5),
            shape("M78,144 L122,144 L118,200 L82,200 Z", "#ECECEC", INK, 3),
            shape("M93,152 L107,152 L112,184 L100,197 L88,184 Z", "#A32E38", INK, 3),
            shape("M76,146 L92,200 L38,200 L48,162 Z M124,146 L108,200 L162,200 L152,162 Z", "#1F1C26", INK, 4),
            shape("M50,170 L72,170 L70,184 L48,184 Z", data(choice, 5)[0], INK, 3),
            shape("M58,46 L142,46 L150,62 L150,112 L138,134 L118,146 L82,146 L62,134 L50,112 L50,62 Z", "#E3B899", INK, 5));
        for (boolean right : new boolean[]{false, true}) {
            var eye = new Group(shape(face[0], "#F7F7F7", INK, 4),
                shape("M69,%1$s h14 v%2$s h-14 Z".formatted(face[2], face[3]), iris, INK, 2));
            if (right) eye.getTransforms().add(new Scale(-1, 1, 100, 0));
            art.getChildren().add(eye);
        }
        art.getChildren().addAll(shape(data(choice, 2)[0], choice[2] == 3 ? "#7A2A2A" : null, INK, 4),
            shape(hair[1], hairColor, INK, 5), shape(face[1], null, INK, 4),
            shape("M3,3 H197 V197 H3 Z", null, AMBER, 6));
        art.getTransforms().add(new Scale(size / 200, size / 200));
        // Group mide solo lo dibujado; el Pane fija el tamaño exacto y recorta el trazo sobrante.
        var frame = new Pane(art);
        frame.setMinSize(size, size); frame.setPrefSize(size, size); frame.setMaxSize(size, size);
        frame.setClip(new javafx.scene.shape.Rectangle(size, size));
        frame.setAccessibleText("Avatar: " + IntStream.range(0, TRAITS.length)
            .mapToObj(i -> TRAITS[i].title() + " " + TRAITS[i].options()[choice[i]].name()).collect(Collectors.joining(", ")));
        return frame;
    }
    private static String[] data(int[] choice, int trait) { return TRAITS[trait].options()[choice[trait]].data(); }
    private static SVGPath shape(String path, String fill, String stroke, double width) {
        var shape = new SVGPath();
        shape.setContent(path);
        shape.setFill(fill == null ? null : Color.web(fill));
        shape.setStroke(stroke == null ? null : Color.web(stroke));
        shape.setStrokeWidth(width);
        return shape;
    }
}
