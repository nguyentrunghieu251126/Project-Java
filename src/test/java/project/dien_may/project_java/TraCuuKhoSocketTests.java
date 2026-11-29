package project.dien_may.project_java;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import project.dien_may.project_java.entity.SanPham;
import project.dien_may.project_java.repository.SanPhamRepository;
import project.dien_may.project_java.service.TonKhoService;
import project.dien_may.project_java.service.mang.TraCuuKhoServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.Socket;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TraCuuKhoSocketTests {
    private TraCuuKhoServer server;
    private final int PORT = 8889;

    @BeforeEach
    public void setUp() throws Exception {
        TonKhoService tonKhoService = new TonKhoService();
        server = new TraCuuKhoServer(tonKhoService, PORT);
        server.start();
        awaitServerReady();
    }

    @AfterEach
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void awaitServerReady() throws Exception {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            try (
                    Socket socket = new Socket("localhost", PORT);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    PrintWriter writer = new PrintWriter(socket.getOutputStream(), true)
            ) {
                socket.setSoTimeout(200);
                assertTrue(reader.readLine().contains("CHAO MUNG"));
                writer.println("QUIT");
                assertEquals("TAM_BIET", reader.readLine());
                return;
            } catch (IOException e) {
                Thread.sleep(20);
            }
        }
        throw new IllegalStateException("Socket server did not start in time.");
    }

    @Test
    public void testSocketMuaVaTraCuu() throws Exception {
        SanPham product = new SanPham();
        product.setMaSanPham(5);
        product.setTenSanPham("May giat");
        product.setMaModel("MG-01");
        product.setThuongHieu("Thuong hieu A");
        product.setDonGia(new BigDecimal("125000"));
        product.setSoLuong(4);
        product.setMucTonToiThieu(3);
        product.setThoiGianBaoHanh(24);
        SanPhamRepository repository = mock(SanPhamRepository.class);
        when(repository.findByDangKinhDoanhTrue()).thenReturn(List.of(product));
        ReflectionTestUtils.setField(server, "sanPhamRepository", repository);
        String productDetails = "ma=5, ten=\"May giat\", model=MG-01, thuongHieu=Thuong hieu A"
                + ", gia=125000, ton=4, mucTonToiThieu=3, baoHanhThang=24";

        try (
                Socket socket = new Socket("localhost", PORT);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                PrintWriter writer = new PrintWriter(socket.getOutputStream(), true)
        ) {
            String greeting = reader.readLine();
            assertTrue(greeting.contains("CHAO MUNG"));

            writer.println("PING");
            assertTrue(reader.readLine().startsWith("OK|PONG|LUONG="));

            writer.println("STATS");
            assertTrue(reader.readLine().startsWith("STATS|SAN_PHAM=1|TONG_TON=4|"));

            writer.println("LIST_PRODUCT");
            assertEquals("LIST_PRODUCT|" + productDetails, reader.readLine());

            writer.println("LOW_STOCK 5");
            assertEquals("LOW_STOCK|" + productDetails, reader.readLine());

            writer.println("MUA 1 2");
            String response = reader.readLine();
            assertTrue(response.contains("MUA_THANH_CONG"));

            writer.println("TRA_CUU abc");
            response = reader.readLine();
            assertTrue(response.startsWith("LOI"));

            writer.println("TRA_CUU 1");
            response = reader.readLine();
            assertTrue(response.contains("TON_KHO 1 8"));

            writer.println("THOAT");
            assertEquals("TAM_BIET", reader.readLine());
        }
    }

    @Test
    public void testQuitAliasClosesConnection() throws Exception {
        try (
                Socket socket = new Socket("localhost", PORT);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                PrintWriter writer = new PrintWriter(socket.getOutputStream(), true)
        ) {
            assertTrue(reader.readLine().contains("CHAO MUNG"));
            writer.println("QUIT");
            assertEquals("TAM_BIET", reader.readLine());
        }
    }
}
