package project.dien_may.project_java.service.mang;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

@Service
public class TraCuuKhoSocketClient {
    private static final String HOST = "127.0.0.1";
    private static final int CONNECT_TIMEOUT_MS = 2000;
    private static final int READ_TIMEOUT_MS = 4000;
    private final int port;

    public TraCuuKhoSocketClient(Environment environment) {
        this.port = environment.getProperty("kho.socket.port", Integer.class, 8888);
    }

    public int getPort() {
        return port;
    }

    public String guiLenh(String command) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            try (
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    PrintWriter writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
                String greeting = reader.readLine();
                if (greeting == null) {
                    throw new IOException("Socket server đã đóng kết nối trước khi gửi lời chào.");
                }

                writer.println(command);
                if (writer.checkError()) {
                    throw new IOException("Không gửi được lệnh tới socket server.");
                }

                String response = reader.readLine();
                if (response == null) {
                    throw new IOException("Socket server đã đóng kết nối trước khi trả lời.");
                }
                return response;
            }
        }
    }
}
