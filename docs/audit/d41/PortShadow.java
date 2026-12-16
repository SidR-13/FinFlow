import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.time.Duration;

/** java PortShadow.java : can a server bind a wildcard port that another socket holds on 127.0.0.1? */
public class PortShadow {
    public static void main(String[] args) throws Exception {
        // Stands in for an unrelated program: accepts connections on loopback and never answers.
        var other = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        int port = other.getLocalPort();
        for (String host : new String[] {null, "127.0.0.1"}) {
            String label = host == null ? "wildcard bind" : "127.0.0.1 bind";
            try {
                var address = host == null ? new InetSocketAddress(port) : new InetSocketAddress(host, port);
                var server = HttpServer.create(address, 0);
                server.createContext("/", e -> { e.sendResponseHeaders(204, -1); e.close(); });
                server.start();
                System.out.println(label + " on the held port: SUCCEEDED (" + server.getAddress() + ")");
                try {
                    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/"))
                            .timeout(Duration.ofSeconds(3)).build();
                    var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());
                    System.out.println("  request to localhost: HTTP " + response.statusCode());
                } catch (HttpTimeoutException e) {
                    System.out.println("  request to localhost: TIMED OUT, our server never saw it");
                }
                server.stop(0);
            } catch (BindException e) {
                System.out.println(label + " on the held port: refused (" + e.getMessage() + ")");
            }
        }
        other.close();
    }
}
