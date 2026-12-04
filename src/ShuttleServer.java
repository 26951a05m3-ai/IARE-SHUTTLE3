import com.sun.net.httpserver.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;

public class ShuttleServer {
    static final Path STATIC = Path.of("static").toAbsolutePath().normalize();

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        BookingService svc = new BookingService(Path.of(System.getenv().getOrDefault("DATA_DIR", "data")));
        HttpServer server = HttpServer.create(new InetSocketAddress(System.getenv().getOrDefault("HOST", "127.0.0.1"), port), 0); // local by default
        server.createContext("/api/", ex -> api(ex, svc));
        server.createContext("/", ShuttleServer::serveStatic);
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.start();
        System.out.println("IARE Shuttle server running on port " + port);
        if (Arrays.asList(args).contains("--open-browser")) {
            try {
                if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE))
                    java.awt.Desktop.getDesktop().browse(java.net.URI.create("http://127.0.0.1:" + port));
            } catch (Exception e) { System.out.println("Open the address manually in your browser."); }
        }
    }

    static void api(HttpExchange ex, BookingService svc) throws IOException {
        try {
            String path = ex.getRequestURI().getPath(), m = ex.getRequestMethod();
            Map<String, String> q = parse(ex.getRequestURI().getRawQuery());
            if (m.equals("GET") && path.equals("/api/trips")) send(ex, 200, svc.tripsJson(q.get("date")));
            else if (m.equals("GET") && path.equals("/api/history")) send(ex, 200, svc.historyJson(q.get("id")));
            else if (m.equals("GET") && path.equals("/api/info")) send(ex, 200, svc.routesJson());
            else if (m.equals("POST") && path.equals("/api/book")) {
                Map<String, String> b = parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                Booking bk = svc.book(b.get("date"), b.get("trip"), b.get("type"), b.get("name"),
                                      b.get("id"), b.get("board"), b.get("drop"));
                send(ex, 200, svc.bookingJson(bk));
            } else if (m.equals("POST") && path.equals("/api/cancel")) {
                Map<String, String> b = parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                Booking bk = svc.cancel(b.get("bookingId"), b.get("id"));
                send(ex, 200, "{\"message\":\"Booking " + Json.esc(bk.getId()) + " cancelled. Your seat is free again.\"}");
            } else send(ex, 404, "{\"error\":\"Not found\"}");
        } catch (IllegalArgumentException e) {
            send(ex, 400, "{\"error\":" + Json.q(e.getMessage()) + "}");
        } catch (Exception e) {
            e.printStackTrace();
            send(ex, 500, "{\"error\":\"Server error\"}");
        }
    }

    static Map<String, String> parse(String s) {
        Map<String, String> map = new HashMap<>();
        if (s == null || s.isEmpty()) return map;
        for (String pair : s.split("&")) {
            String[] kv = pair.split("=", 2);
            map.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return map;
    }

    static void send(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    static void serveStatic(HttpExchange ex) throws IOException {
        String p = ex.getRequestURI().getPath();
        if (p.equals("/")) p = "/index.html";
        Path f = STATIC.resolve(p.substring(1)).normalize();
        if (!f.startsWith(STATIC) || !Files.isRegularFile(f)) {
            byte[] nf = "Not found".getBytes();
            ex.sendResponseHeaders(404, nf.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(nf); }
            return;
        }
        String n = f.getFileName().toString();
        String type = n.endsWith(".html") ? "text/html; charset=utf-8" : n.endsWith(".css") ? "text/css"
            : n.endsWith(".js") ? "application/javascript" : n.endsWith(".svg") ? "image/svg+xml"
            : n.endsWith(".png") ? "image/png" : n.endsWith(".jpg") || n.endsWith(".jpeg") ? "image/jpeg" : "application/octet-stream";
        byte[] data = Files.readAllBytes(f);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(200, data.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(data); }
    }
}
