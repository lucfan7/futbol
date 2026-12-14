package futbol.web;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/** Constructor de JSON minimo, para no depender de librerias externas. */
class Json {
    private final StringBuilder sb = new StringBuilder();
    /** Por cada nivel abierto: true si todavia no se escribio ningun elemento. */
    private final Deque<Boolean> primero = new ArrayDeque<>();

    private void coma() {
        if (!primero.isEmpty()) {
            if (!primero.pop()) sb.append(',');
            primero.push(false);
        }
    }

    private Json clave(String k) {
        coma();
        sb.append(str(k)).append(':');
        return this;
    }

    Json abrir() {
        coma();
        sb.append('{');
        primero.push(true);
        return this;
    }

    Json cerrar() {
        sb.append('}');
        primero.pop();
        return this;
    }

    Json obj(String k) {
        clave(k);
        sb.append('{');
        primero.push(true);
        return this;
    }

    Json lista(String k) {
        clave(k);
        sb.append('[');
        primero.push(true);
        return this;
    }

    Json item() {
        return abrir();
    }

    Json cerrarLista() {
        sb.append(']');
        primero.pop();
        return this;
    }

    Json num(String k, double v) {
        clave(k);
        sb.append(v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.4f", v));
        return this;
    }

    Json str(String k, String v) {
        clave(k);
        sb.append(str(v));
        return this;
    }

    Json bool(String k, boolean v) {
        clave(k);
        sb.append(v);
        return this;
    }

    Json arrNum(String k, int... vs) {
        clave(k);
        sb.append('[');
        for (int i = 0; i < vs.length; i++) sb.append(i > 0 ? "," : "").append(vs[i]);
        sb.append(']');
        return this;
    }

    static String str(String s) {
        StringBuilder o = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> o.append("\\\"");
                case '\\' -> o.append("\\\\");
                case '\n' -> o.append("\\n");
                case '\r' -> o.append("\\r");
                case '\t' -> o.append("\\t");
                default -> {
                    if (c < 0x20) o.append(String.format("\\u%04x", (int) c));
                    else o.append(c);
                }
            }
        }
        return o.append('"').toString();
    }

    @Override
    public String toString() {
        return sb.toString();
    }
}
