package project.dien_may.project_java.service.mang;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import project.dien_may.project_java.entity.SanPham;
import project.dien_may.project_java.repository.SanPhamRepository;
import project.dien_may.project_java.service.TonKhoService;
import project.dien_may.project_java.service.TonKhoKhongDuException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class TraCuuKhoServer {
    private static final int DEFAULT_PORT = 8888;
    private final TonKhoService tonKhoService;
    private final int port;
    private boolean running = false;
    private ServerSocket serverSocket;
    private final AtomicInteger activeClients = new AtomicInteger();

    @Autowired(required = false)
    private SanPhamRepository sanPhamRepository;

    public TraCuuKhoServer(TonKhoService tonKhoService) {
        this(tonKhoService, resolvePort(System.getProperty("kho.socket.port")));
    }

    @Autowired
    public TraCuuKhoServer(TonKhoService tonKhoService, Environment environment) {
        this(tonKhoService, resolvePort(environment.getProperty("kho.socket.port")));
    }

    public TraCuuKhoServer(TonKhoService tonKhoService, int port) {
        this.tonKhoService = tonKhoService;
        this.port = port;
    }

    private static int resolvePort(String configuredPort) {
        if (configuredPort != null && !configuredPort.isBlank()) {
            return Integer.parseInt(configuredPort.trim());
        }
        return DEFAULT_PORT;
    }

    @PostConstruct
    public void start() {
        if (running) {
            return;
        }

        running = true;
        new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                System.out.println("[SERVER] TraCuuKhoServer da khoi dong thanh cong tren port " + port);
                while (running) {
                    Socket clientSocket = serverSocket.accept();
                    System.out.println("[SERVER] Client moi ket noi: " + clientSocket.getRemoteSocketAddress());
                    new Thread(new ClientHandler(clientSocket, tonKhoService, sanPhamRepository, activeClients),
                            "socket-worker-" + clientSocket.getPort()).start();
                }
            } catch (Exception e) {
                if (running) {
                    System.err.println("[SERVER] Loi Server Socket: " + e.getMessage());
                }
            }
        }, "SocketServer-Thread").start();
    }

    @PreDestroy
    public void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (Exception ignored) {
        }
    }

    private static class ClientHandler implements Runnable {
        private final Socket socket;
        private final TonKhoService tonKhoService;
        private final SanPhamRepository sanPhamRepository;
        private final AtomicInteger activeClients;

        public ClientHandler(Socket socket, TonKhoService tonKhoService, SanPhamRepository sanPhamRepository,
                AtomicInteger activeClients) {
            this.socket = socket;
            this.tonKhoService = tonKhoService;
            this.sanPhamRepository = sanPhamRepository;
            this.activeClients = activeClients;
        }

        @Override
        public void run() {
            String clientThread = Thread.currentThread().getName();
            activeClients.incrementAndGet();
            try (
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    PrintWriter writer = new PrintWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
                writer.println("CHAO MUNG DEN VOI SERVER KHO DIEN MAY");
                String line;
                while ((line = reader.readLine()) != null) {
                    System.out.println("[" + clientThread + "] Nhan lenh: " + line);
                    if (line.isBlank()) {
                        writer.println("LOI Lenh khong hop le");
                        continue;
                    }

                    String[] parts = line.trim().split("\\s+");
                    String command = parts[0].toUpperCase(Locale.ROOT);
                    try {
                    if ("PING".equals(command) && parts.length == 1) {
                        writer.println("OK|PONG|LUONG=" + clientThread);
                    } else if ("STATS".equals(command) && parts.length == 1) {
                        List<SanPham> products = sanPhamRepository == null
                                ? List.of()
                                : sanPhamRepository.findByDangKinhDoanhTrue();
                        int totalStock = products.stream().mapToInt(SanPham::getSoLuong).sum();
                        writer.println("STATS|SAN_PHAM=" + products.size()
                                + "|TONG_TON=" + totalStock
                                + "|CLIENT_DANG_KET_NOI=" + activeClients.get()
                                + "|LUONG=" + clientThread);
                    } else if (("LIST_PRODUCT".equals(command) || "LIST_TOUR".equals(command))
                            && parts.length == 1) {
                        List<SanPham> products = sanPhamRepository == null
                                ? List.of()
                                : sanPhamRepository.findByDangKinhDoanhTrue();
                        String danhSach = products.stream()
                                .map(ClientHandler::formatProduct)
                                .reduce((a, b) -> a + " ; " + b)
                                .orElse("Chưa có sản phẩm.");
                        writer.println("LIST_PRODUCT|" + danhSach);
                    } else if ("LOW_STOCK".equals(command) || "LOW_SEAT".equals(command)) {
                        if (parts.length != 2) {
                            writer.println("LOI Cu phap LOW_STOCK <nguong>");
                            continue;
                        }
                        int nguong = Integer.parseInt(parts[1]);
                        if (nguong < 0 || nguong > 10000) {
                            writer.println("LOI Nguong phai trong khoang 0 den 10000");
                            continue;
                        }
                        List<SanPham> products = sanPhamRepository == null
                                ? List.of()
                                : sanPhamRepository.findByDangKinhDoanhTrue().stream()
                                        .filter(sp -> sp.getSoLuong() <= nguong)
                                        .toList();
                        String danhSach = products.stream()
                                .map(ClientHandler::formatProduct)
                                .reduce((a, b) -> a + " ; " + b)
                                .orElse("Không có sản phẩm dưới ngưỡng.");
                        writer.println("LOW_STOCK|" + danhSach);
                    } else if ("TRA_CUU".equals(command)) {
                            if (parts.length != 2) {
                                writer.println("LOI Cu phap TRA_CUU <maSanPham>");
                                continue;
                            }
                            int maSP = Integer.parseInt(parts[1]);
                            int ton = tonKhoService.getTonKho(maSP);
                            writer.println("TON_KHO " + maSP + " " + ton);
                        } else if ("MUA".equals(command)) {
                            if (parts.length != 3) {
                                writer.println("LOI Cu phap MUA <maSanPham> <soLuong>");
                                continue;
                            }
                            int maSP = Integer.parseInt(parts[1]);
                            int soLuong = Integer.parseInt(parts[2]);
                            if (maSP <= 0 || soLuong <= 0) {
                                writer.println("LOI Ma san pham va so luong phai lon hon 0");
                                continue;
                            }
                            try {
                                tonKhoService.truTonKho(maSP, soLuong);
                                writer.println("MUA_THANH_CONG SP=" + maSP + " SL=" + soLuong
                                        + " TON=" + tonKhoService.getTonKho(maSP) + " LUONG=" + clientThread);
                            } catch (TonKhoKhongDuException e) {
                                writer.println("MUA_THAT_BAI TON=" + tonKhoService.getTonKho(maSP)
                                        + " LUONG=" + clientThread + " " + e.getMessage());
                            }
                        } else if (("THOAT".equals(command) || "QUIT".equals(command)) && parts.length == 1) {
                            writer.println("TAM_BIET");
                            break;
                        } else {
                            writer.println("LOI Lenh khong hop le");
                        }
                    } catch (NumberFormatException e) {
                        writer.println("LOI Ma san pham va so luong phai la so nguyen");
                    } catch (Exception e) {
                        System.err.println("[" + clientThread + "] Loi xu ly lenh: " + line);
                        e.printStackTrace(System.err);
                        writer.println("LOI Khong the xu ly lenh. Kiem tra log server.");
                    }
                }
            } catch (Exception e) {
                System.err.println("[" + clientThread + "] Loi xu ly client: " + e.getMessage());
            } finally {
                activeClients.decrementAndGet();
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }

        private static String formatProduct(SanPham product) {
            return "ma=" + product.getMaSanPham()
                    + ", ten=\"" + product.getTenSanPham() + "\""
                    + ", model=" + product.getMaModel()
                    + ", thuongHieu=" + product.getThuongHieu()
                    + ", gia=" + product.getDonGia().toPlainString()
                    + ", ton=" + product.getSoLuong()
                    + ", mucTonToiThieu=" + product.getMucTonToiThieu()
                    + ", baoHanhThang=" + product.getThoiGianBaoHanh();
        }
    }
}
