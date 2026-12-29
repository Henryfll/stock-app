package ec.stockapp.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ec.stockapp.kernel.seguridad.VerificadorTokenServicio;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Doble de identidad-acceso para probar el gateway sin base de datos. */
class IdentidadFalsa implements AutoCloseable {

    final HttpServer servidor;
    final VerificadorTokenServicio verificador;
    final List<String> tokensCerrados = new CopyOnWriteArrayList<>();
    final List<String> llamadas = new CopyOnWriteArrayList<>();
    volatile String ultimoTokenInterno;
    volatile String ultimaCookieRecibida;
    volatile String ultimoEncabezadoServicio;

    IdentidadFalsa(VerificadorTokenServicio verificador) throws IOException {
        this.verificador = verificador;
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        servidor.createContext("/", this::atender);
        servidor.start();
    }

    String url() {
        return "http://localhost:" + servidor.getAddress().getPort();
    }

    private static String sesion(String estado, String tipo, boolean temporal, boolean terminos) {
        boolean admin = "ADMINISTRADOR".equals(tipo);
        return "{\"sesionId\":9,\"cuentaId\":7,\"tipo\":\"" + tipo + "\",\"nombre\":\"Ana\","
                + (admin ? "\"negocioId\":null,\"membresiaId\":null,\"estadoNegocio\":null," : "\"negocioId\":42,\"membresiaId\":3,\"estadoNegocio\":\"" + estado + "\",")
                + "\"esDueno\":true,\"permisos\":[\"ADMINISTRAR_EQUIPO\"],\"locales\":[1],\"claveTemporal\":" + temporal
                + ",\"terminosPendientes\":" + terminos + "}";
    }

    private void atender(HttpExchange e) throws IOException {
        String ruta = e.getRequestURI().getPath();
        String cuerpo = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        llamadas.add(e.getRequestMethod() + " " + ruta);
        if (ruta.startsWith("/internal/")) {
            ultimoEncabezadoServicio = e.getRequestHeaders().getFirst("X-Token-Servicio");
            try {
                verificador.verificar(ultimoEncabezadoServicio);
            } catch (RuntimeException ex) {
                responder(e, 401, "{\"code\":\"NO_AUTENTICADO\"}");
                return;
            }
        } else {
            ultimoTokenInterno = e.getRequestHeaders().getFirst("X-Token-Interno");
            ultimaCookieRecibida = e.getRequestHeaders().getFirst("Cookie");
        }
        switch (ruta) {
            case "/internal/sesiones/introspeccion" -> {
                if (cuerpo.contains("tok-ok")) {
                    responder(e, 200, sesion("ACTIVO", "NEGOCIO", false, false));
                } else if (cuerpo.contains("tok-susp")) {
                    responder(e, 200, sesion("SUSPENDIDO", "NEGOCIO", false, false));
                } else if (cuerpo.contains("tok-temp")) {
                    responder(e, 200, sesion("ACTIVO", "NEGOCIO", true, false));
                } else if (cuerpo.contains("tok-terminos")) {
                    responder(e, 200, sesion("ACTIVO", "NEGOCIO", false, true));
                } else if (cuerpo.contains("tok-admin-rea")) {
                    responder(e, 200, sesion("ACTIVO", "ADMINISTRADOR", false, false).replace("\"terminosPendientes\":false}",
                            "\"terminosPendientes\":false,\"reautenticadaHasta\":" + (System.currentTimeMillis() / 1000 + 200) + "}"));
                } else if (cuerpo.contains("tok-admin")) {
                    responder(e, 200, sesion("ACTIVO", "ADMINISTRADOR", false, false));
                } else if (cuerpo.contains("tok-caido")) {
                    responder(e, 500, "{}");
                } else {
                    responder(e, 401, "{\"code\":\"NO_AUTENTICADO\"}");
                }
            }
            case "/internal/auth/login" -> {
                if (cuerpo.contains("admin@stockapp.ec") && cuerpo.contains("bien") && cuerpo.contains("\"codigo\":\"123456\"")) {
                    responder(e, 200, "{\"token\":\"tok-admin\",\"claveTemporal\":false,\"terminosPendientes\":false,\"tipo\":\"ADMINISTRADOR\"}");
                } else if (cuerpo.contains("ana@tienda.ec") && cuerpo.contains("bien")) {
                    responder(e, 200, "{\"token\":\"tok-ok\",\"claveTemporal\":false,\"terminosPendientes\":false,\"tipo\":\"NEGOCIO\"}");
                } else if (cuerpo.contains("bloqueada")) {
                    responder(e, 423, "{\"code\":\"CUENTA_BLOQUEADA\",\"detail\":\"Demasiados intentos.\"}");
                } else {
                    responder(e, 401, "{\"code\":\"CREDENCIALES_INVALIDAS\",\"detail\":\"Correo o contraseña incorrectos.\"}");
                }
            }
            case "/internal/sesiones/reautenticar" -> {
                if (cuerpo.contains("\"clave\":\"bien\"") && cuerpo.contains("\"codigo\":\"123456\"")) {
                    responder(e, 200, "{\"reautenticadaHasta\":" + (System.currentTimeMillis() / 1000 + 300) + "}");
                } else {
                    responder(e, 401, "{\"code\":\"CREDENCIALES_INVALIDAS\",\"detail\":\"Correo o contraseña incorrectos.\"}");
                }
            }
            case "/internal/sesiones/cerrar" -> {
                tokensCerrados.add(cuerpo);
                responder(e, 200, "{}");
            }
            case "/internal/auth/recuperacion/solicitar", "/internal/auth/recuperacion/restablecer" -> responder(e, 200, "{}");
            default -> responder(e, 200, "{\"eco\":true}");
        }
    }

    private static void responder(HttpExchange e, int estado, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json");
        e.sendResponseHeaders(estado, bytes.length);
        e.getResponseBody().write(bytes);
        e.close();
    }

    @Override
    public void close() {
        servidor.stop(0);
    }
}
