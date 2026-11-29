(() => {
    const root = document.querySelector(".kiem-thu-kho");
    if (!root) return;

    const sanPham = document.getElementById("sanPhamDemo");
    const anhSanPham = document.getElementById("anhSanPhamDemo");
    const anhTrong = document.getElementById("anhSanPhamTrong");
    const tonKho = document.getElementById("tonKhoThucTe");
    const nhatKy = document.getElementById("nhatKyMuaHang");
    const trangThai = document.getElementById("trangThaiTacVu");
    const nutLamMoi = document.getElementById("lamMoiTonKho");
    const nutMua = document.getElementById("muaMotSanPham");
    const nutKetNoi = document.getElementById("ketNoiSocket");
    const nutNgatKetNoi = document.getElementById("ngatKetNoiSocket");
    const trangThaiSocket = document.getElementById("trangThaiSocket");
    const ketQuaLenh = document.getElementById("ketQuaLenh");
    const nhatKyGiaoThuc = document.getElementById("nhatKyGiaoThuc");
    const gioiHanNhatKy = document.getElementById("gioiHanNhatKy");
    const nutMoPhong = document.getElementById("chayMoPhong");
    const ketQuaMoPhong = document.getElementById("ketQuaMoPhong");
    const csrf = root.dataset.csrfToken || "";
    let socketConnected = false;

    const themDong = (noiDung, thanhCong, luongXuLy) => {
        const dong = document.createElement("li");
        dong.className = thanhCong ? "terminal-thanh-cong" : "terminal-that-bai";
        dong.textContent = `${noiDung}${luongXuLy ? ` | Luồng xử lý: ${luongXuLy}` : ""}`;
        nhatKy.appendChild(dong);
        nhatKy.scrollTop = nhatKy.scrollHeight;
    };

    const themNhatKyGiaoThuc = (noiDung, loai) => {
        const dong = document.createElement("li");
        dong.className = loai;
        const gio = new Date().toLocaleTimeString("vi-VN", { hour12: false });
        dong.textContent = `[${gio}] ${noiDung}`;
        nhatKyGiaoThuc.appendChild(dong);

        const soDongToiDa = Math.max(1, Math.min(200, Number(gioiHanNhatKy.value) || 22));
        while (nhatKyGiaoThuc.children.length > soDongToiDa) {
            nhatKyGiaoThuc.firstElementChild.remove();
        }
        nhatKyGiaoThuc.scrollTop = nhatKyGiaoThuc.scrollHeight;
    };

    const xoaGoiY = () => {
        const goiY = nhatKy.querySelector(".terminal-goi-y");
        if (goiY) goiY.remove();
    };

    const capNhatTrangThaiSocket = (connected) => {
        socketConnected = connected;
        trangThaiSocket.textContent = connected ? "● Đã kết nối" : "● Chưa kết nối";
        trangThaiSocket.classList.toggle("socket-connected", connected);
        trangThaiSocket.classList.toggle("socket-disconnected", !connected);
        nutKetNoi.disabled = connected;
        nutNgatKetNoi.disabled = !connected;
        document.querySelectorAll("[data-socket-command]").forEach((button) => {
            button.disabled = !connected;
        });
        nutMoPhong.disabled = !connected || !sanPham.value;
    };

    const capNhatAnhSanPham = () => {
        const luaChon = sanPham.selectedOptions[0];
        const duongDanAnh = luaChon?.dataset.anh || "";
        anhSanPham.onerror = () => {
            anhSanPham.hidden = true;
            anhTrong.hidden = false;
        };
        anhSanPham.hidden = !duongDanAnh;
        anhTrong.hidden = Boolean(duongDanAnh);
        anhSanPham.alt = luaChon?.textContent.trim() || "";
        if (duongDanAnh) anhSanPham.src = duongDanAnh;
        else anhSanPham.removeAttribute("src");
    };

    const docJson = async (response) => {
        try {
            return await response.json();
        } catch {
            throw new Error("Máy chủ không trả về kết quả hợp lệ. Vui lòng thử lại.");
        }
    };

    const lamMoiTonKho = async () => {
        const maSanPham = sanPham.value;
        if (!maSanPham) return;
        nutLamMoi.disabled = true;
        trangThai.textContent = "Đang lấy số lượng mới nhất...";
        try {
            const response = await fetch(`${root.dataset.tonKhoUrl}/${encodeURIComponent(maSanPham)}`, {
                cache: "no-store",
                headers: { Accept: "application/json" }
            });
            const duLieu = await docJson(response);
            if (!response.ok) throw new Error(duLieu.message || "Không thể tải tồn kho.");
            tonKho.textContent = `${duLieu.tonKho} sản phẩm — ${duLieu.tenSanPham}`;
            trangThai.textContent = "Đã cập nhật từ dữ liệu trong hệ thống.";
        } catch (error) {
            trangThai.textContent = error.message;
            themDong(`Không thể làm mới tồn kho: ${error.message}`, false);
        } finally {
            nutLamMoi.disabled = false;
        }
    };

    const muaMotSanPham = async (nguoiMua) => {
        const response = await fetch(root.dataset.muaUrl, {
            method: "POST",
            headers: {
                "Content-Type": "application/json",
                Accept: "application/json",
                "X-CSRF-TOKEN": csrf
            },
            body: JSON.stringify({
                maSanPham: Number(sanPham.value),
                nguoiMua
            })
        });
        const duLieu = await docJson(response);
        if (!response.ok && response.status !== 409) {
            throw new Error(duLieu.thongDiep || "Không thể đặt mua.");
        }
        const dong = duLieu.thanhCong
            ? `${duLieu.nguoiMua} đã mua ${duLieu.soLuong} sản phẩm; trong kho còn ${duLieu.tonKho}.`
            : `${duLieu.nguoiMua} không mua được: ${duLieu.thongDiep} Trong kho còn ${duLieu.tonKho}.`;
        themDong(dong, duLieu.thanhCong, duLieu.luongXuLy);
        tonKho.textContent = `${duLieu.tonKho} sản phẩm`;
        return duLieu;
    };

    const guiLenh = async (lenh, nguong) => {
        const wireCommand = nguong === undefined ? lenh : `${lenh} ${nguong}`;
        themNhatKyGiaoThuc(`-> ${wireCommand}`, "socket-send");
        let response;
        try {
            response = await fetch(root.dataset.socketCommandUrl, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Accept: "application/json",
                    "X-CSRF-TOKEN": csrf
                },
                body: JSON.stringify({ lenh, nguong })
            });
        } catch (error) {
            themNhatKyGiaoThuc(`<- Lỗi kết nối: ${error.message}`, "socket-error");
            throw error;
        }
        const duLieu = await docJson(response);
        if (duLieu.phanHoi) {
            themNhatKyGiaoThuc(`<- ${duLieu.phanHoi}`, duLieu.thanhCong ? "socket-receive" : "socket-error");
            ketQuaLenh.textContent = duLieu.phanHoi;
        } else {
            themNhatKyGiaoThuc(`<- ${duLieu.thongDiep}`, "socket-error");
            ketQuaLenh.textContent = duLieu.thongDiep || "Không nhận được phản hồi.";
        }
        if (!response.ok) {
            if (response.status === 503) capNhatTrangThaiSocket(false);
            throw new Error(duLieu.thongDiep || "Lệnh không thành công.");
        }
        return duLieu;
    };

    const guiLenhAnToan = async (lenh, nguong) => {
        try {
            return await guiLenh(lenh, nguong);
        } catch (error) {
            ketQuaLenh.textContent = error.message;
            return null;
        }
    };

    const chonTab = (tab) => {
        const laMoPhong = tab === "simulation";
        document.getElementById("tabKetQuaLenh").classList.toggle("active", !laMoPhong);
        document.getElementById("tabKetQuaLenh").setAttribute("aria-selected", String(!laMoPhong));
        document.getElementById("tabMoPhong").classList.toggle("active", laMoPhong);
        document.getElementById("tabMoPhong").setAttribute("aria-selected", String(laMoPhong));
        document.getElementById("panelKetQuaLenh").hidden = laMoPhong;
        document.getElementById("panelMoPhong").hidden = !laMoPhong;
    };

    nutLamMoi.addEventListener("click", lamMoiTonKho);
    sanPham.addEventListener("change", () => {
        capNhatAnhSanPham();
        lamMoiTonKho();
        nutMoPhong.disabled = !socketConnected || !sanPham.value;
    });

    nutMua.addEventListener("click", async () => {
        nutMua.disabled = true;
        trangThai.textContent = "Đang xử lý yêu cầu mua hàng...";
        xoaGoiY();
        try {
            await muaMotSanPham("Khách hàng trên web");
            trangThai.textContent = "Đã xử lý xong yêu cầu mua hàng.";
        } catch (error) {
            trangThai.textContent = error.message;
            themDong(`Không thể đặt mua: ${error.message}`, false);
        } finally {
            nutMua.disabled = false;
        }
    });

    nutKetNoi.addEventListener("click", async () => {
        nutKetNoi.disabled = true;
        const result = await guiLenhAnToan("PING");
        capNhatTrangThaiSocket(Boolean(result?.thanhCong));
    });

    nutNgatKetNoi.addEventListener("click", async () => {
        nutNgatKetNoi.disabled = true;
        await guiLenhAnToan("QUIT");
        capNhatTrangThaiSocket(false);
        ketQuaLenh.textContent = "Đã ngắt kết nối.";
    });

    document.querySelectorAll("[data-socket-command]").forEach((button) => {
        button.addEventListener("click", async () => {
            const command = button.dataset.socketCommand;
            const threshold = command === "LOW_STOCK"
                ? Number(document.getElementById("nguongTonThap").value)
                : undefined;
            await guiLenhAnToan(command, threshold);
        });
    });

    document.getElementById("tabKetQuaLenh").addEventListener("click", () => chonTab("commands"));
    document.getElementById("tabMoPhong").addEventListener("click", () => chonTab("simulation"));
    gioiHanNhatKy.addEventListener("change", () => {
        const max = Math.max(1, Math.min(200, Number(gioiHanNhatKy.value) || 22));
        gioiHanNhatKy.value = max;
        while (nhatKyGiaoThuc.children.length > max) nhatKyGiaoThuc.firstElementChild.remove();
    });

    nutMoPhong.addEventListener("click", async () => {
        const customerCount = Number(document.getElementById("soKhachMoPhong").value);
        const quantity = Number(document.getElementById("soLuongMoiKhach").value);
        if (!Number.isInteger(customerCount) || customerCount < 1 || customerCount > 50
                || !Number.isInteger(quantity) || quantity < 1 || quantity > 100) {
            ketQuaMoPhong.textContent = "Số khách phải từ 1–50, số lượng mỗi khách từ 1–100.";
            return;
        }

        nutMoPhong.disabled = true;
        ketQuaMoPhong.textContent = `Đang xử lý ${customerCount} khách cùng mua ${quantity} sản phẩm...`;
        const productId = Number(sanPham.value);
        const requests = Array.from({ length: customerCount }, (_, index) => {
            const buyer = `Khách hàng ${String(index + 1).padStart(2, "0")}`;
            const command = `MUA ${productId} ${quantity}`;
            themNhatKyGiaoThuc(`-> ${command} (${buyer})`, "socket-send");
            return fetch(root.dataset.socketPurchaseUrl, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Accept: "application/json",
                    "X-CSRF-TOKEN": csrf
                },
                body: JSON.stringify({
                    maSanPham: productId,
                    soLuong: quantity,
                    nguoiMua: buyer
                })
            }).then(async (response) => {
                const data = await docJson(response);
                if (data.luongXuLy) {
                    const prefix = data.thanhCong ? "MUA_THANH_CONG" : "MUA_THAT_BAI";
                    themNhatKyGiaoThuc(
                        `<- ${prefix} TON=${data.tonKho} LUONG=${data.luongXuLy} (${buyer})`,
                        data.thanhCong ? "socket-receive" : "socket-error");
                } else {
                    themNhatKyGiaoThuc(`<-${data.thongDiep} (${buyer})`, "socket-error");
                }
                if (!response.ok && response.status !== 409) {
                    throw new Error(data.thongDiep || "Không thể gửi yêu cầu mua.");
                }
                return data;
            }).catch((error) => {
                themNhatKyGiaoThuc(`<-${error.message} (${buyer})`, "socket-error");
                throw error;
            });
        });

        try {
            const outcomes = await Promise.allSettled(requests);
            const purchases = outcomes
                .filter((outcome) => outcome.status === "fulfilled")
                .map((outcome) => outcome.value);
            const successCount = purchases.filter((purchase) => purchase.thanhCong).length;
            const noStockCount = purchases.length - successCount;
            const connectionErrors = outcomes.length - purchases.length;
            ketQuaMoPhong.textContent =
                `${successCount} khách mua thành công; ${noStockCount} khách không đủ hàng; `
                + `${connectionErrors} lỗi kết nối.`;
        } finally {
            nutMoPhong.disabled = !socketConnected || !sanPham.value;
            await lamMoiTonKho();
        }
    });

    capNhatAnhSanPham();
    capNhatTrangThaiSocket(false);
    if (sanPham.value) lamMoiTonKho();
})();
