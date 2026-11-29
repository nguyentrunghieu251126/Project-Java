package project.dien_may.project_java.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import project.dien_may.project_java.entity.SanPham;
import project.dien_may.project_java.repository.SanPhamRepository;
import project.dien_may.project_java.service.TonKhoKhongDuException;
import project.dien_may.project_java.service.TonKhoService;
import project.dien_may.project_java.service.mang.TraCuuKhoSocketClient;

import java.io.IOException;
import java.util.Locale;

@Controller
public class KiemThuKhoController {
    private final SanPhamRepository sanPhamRepository;
    private final TonKhoService tonKhoService;
    private final TraCuuKhoSocketClient socketClient;

    @Autowired
    public KiemThuKhoController(SanPhamRepository sanPhamRepository, TonKhoService tonKhoService,
            TraCuuKhoSocketClient socketClient) {
        this.sanPhamRepository = sanPhamRepository;
        this.tonKhoService = tonKhoService;
        this.socketClient = socketClient;
    }

    public KiemThuKhoController(SanPhamRepository sanPhamRepository, TonKhoService tonKhoService) {
        this(sanPhamRepository, tonKhoService, null);
    }

    @GetMapping("/kiem-thu-kho")
    public String trangKiemThu(Model model) {
        model.addAttribute("danhSachSanPham", sanPhamRepository.findByDangKinhDoanhTrue());
        model.addAttribute("socketPort", socketClient == null ? 9090 : socketClient.getPort());
        return "KiemThuKho";
    }

    @PostMapping("/kiem-thu-kho/socket/lenh")
    @ResponseBody
    public ResponseEntity<SocketCommandResponse> guiLenhSocket(@RequestBody SocketCommandRequest request) {
        if (socketClient == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new SocketCommandResponse(false, "", "", "Socket client chưa sẵn sàng."));
        }
        if (request == null || request.lenh() == null) {
            return ResponseEntity.badRequest()
                    .body(new SocketCommandResponse(false, "", "", "Lệnh không hợp lệ."));
        }

        String command = switch (request.lenh().trim().toUpperCase(Locale.ROOT)) {
            case "PING" -> "PING";
            case "STATS" -> "STATS";
            case "LIST_PRODUCT", "LIST_TOUR" -> "LIST_PRODUCT";
            case "LOW_STOCK", "LOW_SEAT" -> {
                if (request.nguong() == null || request.nguong() < 0 || request.nguong() > 10000) {
                    yield null;
                }
                yield "LOW_STOCK " + request.nguong();
            }
            case "THOAT" -> "THOAT";
            case "QUIT" -> "QUIT";
            default -> null;
        };
        if (command == null) {
            return ResponseEntity.badRequest()
                    .body(new SocketCommandResponse(false, "", "", "Lệnh hoặc ngưỡng không hợp lệ."));
        }

        try {
            String response = socketClient.guiLenh(command);
            boolean success = !response.startsWith("LOI");
            return ResponseEntity.status(success ? HttpStatus.OK : HttpStatus.BAD_REQUEST)
                    .body(new SocketCommandResponse(success, command, response,
                            success ? "Đã nhận phản hồi từ socket server." : response));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new SocketCommandResponse(false, command, "",
                            "Không kết nối được socket server: " + e.getMessage()));
        }
    }

    @PostMapping("/kiem-thu-kho/socket/mua")
    @ResponseBody
    public ResponseEntity<SocketPurchaseResponse> muaQuaSocket(@RequestBody SocketPurchaseRequest request) {
        if (socketClient == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new SocketPurchaseResponse(false, "Khách hàng", 0, null,
                            "Socket client chưa sẵn sàng.", null));
        }
        if (request == null || request.maSanPham() == null || request.maSanPham() <= 0
                || request.soLuong() == null || request.soLuong() < 1 || request.soLuong() > 100
                || request.nguoiMua() == null || request.nguoiMua().isBlank()
                || request.nguoiMua().length() > 80) {
            return ResponseEntity.badRequest().body(new SocketPurchaseResponse(false, "Khách hàng", 0, null,
                    "Thông tin người mua hoặc số lượng không hợp lệ.", null));
        }

        sanPhamRepository.findById(request.maSanPham())
                .filter(SanPham::isDangKinhDoanh)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        try {
            String response = socketClient.guiLenh(
                    "MUA " + request.maSanPham() + " " + request.soLuong());
            boolean success = response.startsWith("MUA_THANH_CONG");
            Integer stock = parseIntField(response, "TON=");
            String threadName = parseStringField(response, "LUONG=");
            String message = success
                    ? "Đặt mua thành công."
                    : response.startsWith("MUA_THAT_BAI")
                            ? "Không đủ hàng trong kho."
                            : "Socket server trả về phản hồi không hợp lệ.";
            SocketPurchaseResponse body = new SocketPurchaseResponse(
                    success, request.nguoiMua(), request.soLuong(), stock, message, threadName);
            return ResponseEntity.status(success ? HttpStatus.OK : HttpStatus.CONFLICT).body(body);
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new SocketPurchaseResponse(false, request.nguoiMua(), request.soLuong(), null,
                            "Không kết nối được socket server: " + e.getMessage(), null));
        }
    }

    private Integer parseIntField(String response, String field) {
        String value = parseStringField(response, field);
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String parseStringField(String response, String field) {
        for (String part : response.split("\\s+")) {
            if (part.startsWith(field)) {
                return part.substring(field.length());
            }
        }
        return null;
    }

    @GetMapping("/kiem-thu-kho/ton-kho/{ma}")
    @ResponseBody
    public TonKhoResponse tonKhoThucTe(@PathVariable Integer ma) {
        var sanPham = sanPhamRepository.findById(ma)
                .filter(item -> item.isDangKinhDoanh())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new TonKhoResponse(sanPham.getMaSanPham(), sanPham.getTenSanPham(), sanPham.getSoLuong());
    }

    @PostMapping("/kiem-thu-kho/mua")
    @ResponseBody
    public ResponseEntity<KetQuaMuaResponse> muaMotSanPham(@RequestBody MuaRequest request) {
        if (request == null || request.maSanPham() == null || request.maSanPham() <= 0
                || request.nguoiMua() == null || request.nguoiMua().isBlank()
                || request.nguoiMua().length() > 80) {
            return ResponseEntity.badRequest().body(new KetQuaMuaResponse(
                    false, "Khách hàng", 1, null, "Thông tin người mua hoặc sản phẩm không hợp lệ.", null));
        }

        Integer maSanPham = request.maSanPham();
        sanPhamRepository.findById(maSanPham)
                .filter(item -> item.isDangKinhDoanh())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        String luongXuLy = Thread.currentThread().getName();
        try {
            tonKhoService.truTonKho(maSanPham, 1);
            return ResponseEntity.ok(new KetQuaMuaResponse(
                    true, request.nguoiMua(), 1, tonKhoService.getTonKho(maSanPham),
                    "Đặt mua thành công.", luongXuLy));
        } catch (TonKhoKhongDuException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new KetQuaMuaResponse(
                    false, request.nguoiMua(), 1, tonKhoService.getTonKho(maSanPham),
                    "Không đủ hàng trong kho.", luongXuLy));
        } catch (OptimisticLockingFailureException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new KetQuaMuaResponse(
                    false, request.nguoiMua(), 1, tonKhoService.getTonKho(maSanPham),
                    "Kho vừa được cập nhật bởi một giao dịch khác. Vui lòng làm mới số lượng kho rồi thử lại.",
                    luongXuLy));
        }
    }

    public record TonKhoResponse(Integer maSanPham, String tenSanPham, Integer tonKho) {
    }

    public record MuaRequest(Integer maSanPham, String nguoiMua) {
    }

    public record KetQuaMuaResponse(
            boolean thanhCong, String nguoiMua, int soLuong, Integer tonKho, String thongDiep, String luongXuLy) {
    }

    public record SocketCommandRequest(String lenh, Integer nguong) {
    }

    public record SocketCommandResponse(boolean thanhCong, String lenh, String phanHoi, String thongDiep) {
    }

    public record SocketPurchaseRequest(Integer maSanPham, Integer soLuong, String nguoiMua) {
    }

    public record SocketPurchaseResponse(
            boolean thanhCong, String nguoiMua, int soLuong, Integer tonKho, String thongDiep, String luongXuLy) {
    }
}
