import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class KiemThuKhoSwingClient extends JFrame {
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Pattern PRODUCT_PATTERN = Pattern.compile(
            "ma=(\\d+), ten=\"(.*?)\", model=(.*?), thuongHieu=(.*?), gia=([0-9.]+), "
                    + "ton=(\\d+), mucTonToiThieu=(\\d+), baoHanhThang=(\\d+)");

    private final JTextField hostField = new JTextField("localhost", 12);
    private final JTextField portField = new JTextField("9090", 5);
    private final JLabel connectionStatus = new JLabel("● Chưa kết nối");
    private final JLabel selectedProductStatus = new JLabel("Chọn sản phẩm để xem tồn kho.");
    private final JLabel simulationSummary = new JLabel("Chưa chạy mô phỏng.");
    private final JTextField productSearch = new JTextField(16);
    private final JSpinner historyLimit = new JSpinner(new SpinnerNumberModel(22, 1, 200, 1));
    private final JSpinner customerCount = new JSpinner(new SpinnerNumberModel(8, 1, 50, 1));
    private final JSpinner quantityPerCustomer = new JSpinner(new SpinnerNumberModel(4, 1, 100, 1));
    private final JTextArea commandOutput = new JTextArea();
    private final JTextArea protocolLog = new JTextArea();
    private final DefaultTableModel productModel = new DefaultTableModel(
            new Object[] { "Mã", "Tên sản phẩm", "Mã mẫu", "Thương hiệu", "Giá bán", "Tồn kho", "Tồn tối thiểu", "Bảo hành" },
            0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final DefaultTableModel simulationModel = new DefaultTableModel(
            new Object[] { "Thứ tự", "Khách hàng", "Kết quả đặt mua", "Luồng xử lý", "Còn lại" }, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable productTable = new JTable(productModel);
    private final JTable simulationTable = new JTable(simulationModel);
    private final TableRowSorter<DefaultTableModel> productSorter = new TableRowSorter<>(productModel);
    private final List<JButton> socketButtons = new ArrayList<>();
    private volatile SocketConnection connection;
    private JButton connectButton;
    private JButton disconnectButton;
    private JButton stockButton;
    private JButton buyButton;
    private JButton simulateButton;

    public KiemThuKhoSwingClient() {
        super("Kiểm thử kho điện máy");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(1000, 680));
        setSize(1220, 790);
        setLocationByPlatform(true);
        setLayout(new BorderLayout(5, 5));
        add(createConnectionBar(), BorderLayout.NORTH);
        add(createMainPanel(), BorderLayout.CENTER);
        add(createProtocolPanel(), BorderLayout.SOUTH);
        setSocketControlsEnabled(false);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                SocketConnection current = connection;
                if (current != null) {
                    current.closeSilently();
                }
            }
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new KiemThuKhoSwingClient().setVisible(true));
    }

    private JPanel createConnectionBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 7));
        bar.setBorder(BorderFactory.createEtchedBorder());
        bar.add(new JLabel("Máy chủ:"));
        bar.add(hostField);
        bar.add(new JLabel("Cổng:"));
        bar.add(portField);
        connectButton = new JButton("Kết nối");
        disconnectButton = new JButton("Ngắt kết nối");
        bar.add(connectButton);
        bar.add(disconnectButton);
        connectionStatus.setForeground(new Color(30, 130, 75));
        bar.add(connectionStatus);
        connectButton.addActionListener(event -> connect());
        disconnectButton.addActionListener(event -> disconnect());
        return bar;
    }

    private JSplitPane createMainPanel() {
        JSplitPane split = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT, createCommandPanel(), createWorkPanel());
        split.setResizeWeight(.33);
        split.setDividerLocation(370);
        split.setBorder(null);
        return split;
    }

    private JPanel createCommandPanel() {
        JPanel quickCommands = new JPanel(new GridLayout(0, 1, 4, 4));
        quickCommands.setBorder(BorderFactory.createTitledBorder("Lệnh nhanh cho kho điện máy"));
        addCommandButton(quickCommands, "1. Kiểm tra máy chủ", "PING");
        addCommandButton(quickCommands, "2. Thống kê kho", "STATS");
        addCommandButton(quickCommands, "3. Danh sách sản phẩm", "LIST_PRODUCT");

        JPanel lookup = new JPanel(new BorderLayout(4, 5));
        lookup.setBorder(BorderFactory.createTitledBorder("Tìm sản phẩm / kiểm tra tồn"));
        JPanel search = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        search.add(productSearch);
        JButton searchButton = new JButton("Tìm");
        search.add(searchButton);
        lookup.add(search, BorderLayout.NORTH);
        productTable.setRowSorter(productSorter);
        productTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        productTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        productTable.getSelectionModel().addListSelectionListener(event -> updateSelectedProduct());
        lookup.add(new JScrollPane(productTable), BorderLayout.CENTER);

        JPanel productActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        stockButton = new JButton("Kiểm tra tồn kho");
        buyButton = new JButton("Đặt mua 1 sản phẩm");
        productActions.add(stockButton);
        productActions.add(buyButton);
        lookup.add(productActions, BorderLayout.SOUTH);

        JPanel left = new JPanel(new BorderLayout(4, 7));
        left.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        left.add(quickCommands, BorderLayout.NORTH);
        left.add(lookup, BorderLayout.CENTER);
        searchButton.addActionListener(event -> filterProducts());
        productSearch.addActionListener(event -> filterProducts());
        stockButton.addActionListener(event -> checkSelectedStock());
        buyButton.addActionListener(event -> buyOneSelectedProduct());
        return left;
    }

    private JPanel createWorkPanel() {
        JPanel right = new JPanel(new BorderLayout(4, 4));
        JTabbedPane tabs = new JTabbedPane();
        commandOutput.setEditable(false);
        commandOutput.setLineWrap(true);
        commandOutput.setWrapStyleWord(true);
        commandOutput.setFont(new java.awt.Font("Monospaced", java.awt.Font.PLAIN, 13));
        tabs.addTab("Kết quả tra cứu", new JScrollPane(commandOutput));
        tabs.addTab("Mô phỏng khách mua đồng thời", createSimulationPanel());
        right.add(tabs, BorderLayout.CENTER);
        selectedProductStatus.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 4));
        right.add(selectedProductStatus, BorderLayout.SOUTH);
        return right;
    }

    private JPanel createSimulationPanel() {
        JPanel panel = new JPanel(new BorderLayout(6, 8));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        controls.add(new JLabel("Số khách cùng đặt mua:"));
        controls.add(customerCount);
        controls.add(new JLabel("Số sản phẩm mỗi khách:"));
        controls.add(quantityPerCustomer);
        simulateButton = new JButton("Chạy mô phỏng");
        socketButtons.add(simulateButton);
        controls.add(simulateButton);
        simulateButton.addActionListener(event -> runSimulation());

        JLabel explanation = new JLabel(
                "<html>Mỗi khách tạo một kết nối riêng. Đơn thành công sẽ trừ tồn kho thật. "
                        + "Chọn sản phẩm trong danh sách trước khi chạy.</html>");
        explanation.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        JPanel header = new JPanel(new BorderLayout());
        header.add(controls, BorderLayout.NORTH);
        header.add(explanation, BorderLayout.CENTER);
        simulationTable.setFillsViewportHeight(true);
        simulationSummary.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        panel.add(header, BorderLayout.NORTH);
        panel.add(new JScrollPane(simulationTable), BorderLayout.CENTER);
        panel.add(simulationSummary, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createProtocolPanel() {
        JPanel panel = new JPanel(new BorderLayout(4, 4));
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        header.add(new JLabel("Nhật ký yêu cầu và phản hồi (→ đã gửi, ← nhận được)"));
        header.add(new JLabel("Lịch sử:"));
        header.add(historyLimit);
        JButton clear = new JButton("Xóa nhật ký");
        header.add(clear);
        clear.addActionListener(event -> protocolLog.setText(""));
        protocolLog.setEditable(false);
        protocolLog.setRows(6);
        protocolLog.setFont(new java.awt.Font("Monospaced", java.awt.Font.PLAIN, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        panel.add(header, BorderLayout.NORTH);
        panel.add(new JScrollPane(protocolLog), BorderLayout.CENTER);
        return panel;
    }

    private void addCommandButton(JPanel parent, String label, String command) {
        JButton button = new JButton(label);
        button.setHorizontalAlignment(JButton.LEFT);
        socketButtons.add(button);
        button.addActionListener(event -> sendCommand(command));
        parent.add(button);
    }

    private void connect() {
        String host = hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (host.isEmpty() || port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            showError("Nhập máy chủ và cổng hợp lệ (1–65535).");
            return;
        }
        connectButton.setEnabled(false);
        connectionStatus.setText("● Đang kết nối...");
        final int socketPort = port;
        new SwingWorker<ConnectResult, Void>() {
            @Override
            protected ConnectResult doInBackground() throws Exception {
                SocketConnection opened = new SocketConnection(host, socketPort);
                try {
                    String ping = opened.send("PING");
                    if (!ping.startsWith("OK|PONG")) {
                        throw new IOException("Phản hồi PING không hợp lệ: " + ping);
                    }
                    return new ConnectResult(opened, ping, opened.send("LIST_PRODUCT"));
                } catch (Exception exception) {
                    opened.closeSilently();
                    throw exception;
                }
            }

            @Override
            protected void done() {
                try {
                    ConnectResult result = get();
                    connection = result.connection;
                    connectionStatus.setForeground(new Color(30, 130, 75));
                    connectionStatus.setText("● Đã kết nối");
                    setSocketControlsEnabled(true);
                    appendProtocol("Gửi: Kiểm tra máy chủ");
                    appendProtocol("Nhận: " + formatResponse(result.ping));
                    appendProtocol("Gửi: Tải danh sách sản phẩm");
                    appendProtocol("Nhận: " + formatResponse(result.products));
                    showCommandResult(result.products);
                    loadProducts(result.products);
                } catch (Exception exception) {
                    connectionStatus.setForeground(new Color(180, 40, 40));
                    connectionStatus.setText("● Chưa kết nối");
                    appendProtocol("Lỗi kết nối: " + rootMessage(exception));
                    showError("Không kết nối được máy chủ kho: " + rootMessage(exception));
                } finally {
                    connectButton.setEnabled(connection == null);
                }
            }
        }.execute();
    }

    private void disconnect() {
        SocketConnection current = connection;
        if (current == null) {
            setSocketControlsEnabled(false);
            return;
        }
        disconnectButton.setEnabled(false);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return current.send("QUIT");
            }

            @Override
            protected void done() {
                try {
                    appendProtocol("Gửi: Ngắt kết nối");
                    appendProtocol("Nhận: " + formatResponse(get()));
                } catch (Exception exception) {
                    appendProtocol("Lỗi: " + rootMessage(exception));
                } finally {
                    current.closeSilently();
                    if (connection == current) {
                        connection = null;
                    }
                    connectionStatus.setForeground(Color.GRAY);
                    connectionStatus.setText("● Chưa kết nối");
                    setSocketControlsEnabled(false);
                    connectButton.setEnabled(true);
                }
            }
        }.execute();
    }

    private void sendCommand(String command) {
        SocketConnection current = connection;
        if (current == null) {
            showError("Hãy kết nối tới máy chủ trước.");
            return;
        }
        appendProtocol("Gửi: " + formatCommand(command));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return current.send(command);
            }

            @Override
            protected void done() {
                try {
                    String response = get();
                    appendProtocol("Nhận: " + formatResponse(response));
                    showCommandResult(response);
                    if (response.startsWith("LIST_PRODUCT|")) {
                        loadProducts(response);
                    }
                } catch (Exception exception) {
                    appendProtocol("Lỗi: " + rootMessage(exception));
                    current.closeSilently();
                    if (connection == current) {
                        connection = null;
                    }
                    connectionStatus.setForeground(new Color(180, 40, 40));
                    connectionStatus.setText("● Mất kết nối");
                    setSocketControlsEnabled(false);
                    connectButton.setEnabled(true);
                    showError("Không nhận được phản hồi: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void filterProducts() {
        String query = productSearch.getText().trim();
        productSorter.setRowFilter(query.isEmpty()
                ? null
                : RowFilter.regexFilter("(?i)" + Pattern.quote(query), 1, 2, 3));
    }

    private void checkSelectedStock() {
        Product product = selectedProduct();
        if (product == null) {
            showError("Chọn sản phẩm trong danh sách trước.");
            return;
        }
        String command = "TRA_CUU " + product.id;
        sendCommandWithAction(command, response -> {
            Matcher matcher = Pattern.compile("TON_KHO\\s+\\d+\\s+(\\d+)").matcher(response);
            if (matcher.matches()) {
                int stock = Integer.parseInt(matcher.group(1));
                selectedProductStatus.setText("Tồn kho thực tế: " + stock + " sản phẩm");
                updateProductStock(product.id, stock);
            }
        });
    }

    private void buyOneSelectedProduct() {
        Product product = selectedProduct();
        if (product == null) {
            showError("Chọn sản phẩm trong danh sách trước.");
            return;
        }
        String command = "MUA " + product.id + " 1";
        sendCommandWithAction(command, response -> {
            Integer stock = fieldInt(response, "TON=");
            if (stock != null) {
                updateProductStock(product.id, stock);
                selectedProductStatus.setText(response.startsWith("MUA_THANH_CONG")
                        ? "Đặt mua thành công. Còn " + stock + " sản phẩm."
                        : "Không đủ hàng. Trong kho còn " + stock + " sản phẩm.");
                sendCommand("LIST_PRODUCT");
            }
        });
    }

    private void sendCommandWithAction(String command, java.util.function.Consumer<String> action) {
        SocketConnection current = connection;
        if (current == null) {
            showError("Hãy kết nối tới máy chủ trước.");
            return;
        }
        appendProtocol("Gửi: " + formatCommand(command));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return current.send(command);
            }

            @Override
            protected void done() {
                try {
                    String response = get();
                    appendProtocol("Nhận: " + formatResponse(response));
                    showCommandResult(response);
                    action.accept(response);
                } catch (Exception exception) {
                    appendProtocol("Lỗi: " + rootMessage(exception));
                    showError("Không nhận được phản hồi: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void runSimulation() {
        Product product = selectedProduct();
        if (product == null) {
            showError("Chọn sản phẩm cần mô phỏng trong danh sách.");
            return;
        }
        int customers = (Integer) customerCount.getValue();
        int quantity = (Integer) quantityPerCustomer.getValue();
        simulationModel.setRowCount(0);
        simulationSummary.setText("Đang xử lý " + customers + " khách cùng đặt mua...");
        simulateButton.setEnabled(false);

        new SwingWorker<SimulationSummary, SimulationResult>() {
            @Override
            protected SimulationSummary doInBackground() throws Exception {
                ExecutorService executor = Executors.newFixedThreadPool(customers);
                CompletionService<SimulationResult> completed = new ExecutorCompletionService<>(executor);
                try {
                    for (int i = 1; i <= customers; i++) {
                        String buyer = String.format(Locale.ROOT, "Khách hàng %02d", i);
                        completed.submit(() -> purchaseWithNewConnection(
                                hostField.getText().trim(), Integer.parseInt(portField.getText().trim()),
                                product.id, quantity, buyer));
                    }
                    int successes = 0;
                    int rejected = 0;
                    int errors = 0;
                    for (int i = 0; i < customers; i++) {
                        SimulationResult result = completed.take().get();
                        publish(result);
                        if (result.success) {
                            successes++;
                        } else if (result.connectionError) {
                            errors++;
                        } else {
                            rejected++;
                        }
                    }
                    return new SimulationSummary(successes, rejected, errors);
                } finally {
                    executor.shutdownNow();
                }
            }

            @Override
            protected void process(List<SimulationResult> results) {
                for (SimulationResult result : results) {
                    simulationModel.addRow(new Object[] {
                            simulationModel.getRowCount() + 1,
                            result.buyer,
                            result.message,
                            result.threadName,
                            result.stock == null ? "—" : result.stock
                    });
                    if (result.response == null) {
                        appendProtocol("Lỗi: " + result.message + " (" + result.buyer + ")");
                    } else {
                        appendProtocol("Nhận: " + formatResponse(result.response) + " (" + result.buyer + ")");
                    }
                }
            }

            @Override
            protected void done() {
                try {
                    SimulationSummary summary = get();
                    simulationSummary.setText("Thành công: " + summary.successes
                            + " | Bị từ chối: " + summary.rejected
                            + " | Lỗi kết nối: " + summary.errors);
                } catch (Exception exception) {
                    simulationSummary.setText("Mô phỏng không hoàn tất: " + rootMessage(exception));
                } finally {
                    simulateButton.setEnabled(connection != null && selectedProduct() != null);
                    sendCommand("LIST_PRODUCT");
                }
            }
        }.execute();
    }

    private SimulationResult purchaseWithNewConnection(
            String host, int port, int productId, int quantity, String buyer) {
        String command = "MUA " + productId + " " + quantity;
        appendProtocol("Gửi: " + formatCommand(command) + " (" + buyer + ")");
        try (SocketConnection temporary = new SocketConnection(host, port)) {
            String response = temporary.send(command);
            temporary.send("THOAT");
            boolean success = response.startsWith("MUA_THANH_CONG");
            Integer stock = fieldInt(response, "TON=");
            String thread = humanThreadName(fieldText(response, "LUONG="));
            String message = success
                    ? "Thành công - mua " + quantity + " sản phẩm"
                    : response.startsWith("MUA_THAT_BAI") ? "Không đủ hàng trong kho" : response;
            return new SimulationResult(buyer, message, thread, stock, response, success, false);
        } catch (Exception exception) {
            return SimulationResult.connectionError(buyer, rootMessage(exception));
        }
    }

    private void loadProducts(String response) {
        List<Product> products = parseProducts(response);
        productModel.setRowCount(0);
        NumberFormat currency = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        for (Product product : products) {
            productModel.addRow(new Object[] {
                    product.id,
                    product.name,
                    product.model,
                    product.brand,
                    currency.format(product.price) + " đ",
                    product.stock,
                    product.minimumStock,
                    product.warrantyMonths + " tháng"
            });
        }
        if (products.isEmpty() && response.startsWith("LIST_PRODUCT|")
                && !response.contains("Chưa có sản phẩm.")) {
            showError("Không đọc được danh sách sản phẩm từ phản hồi socket.");
        }
        selectedProductStatus.setText(products.isEmpty()
                ? "Chưa có sản phẩm để hiển thị."
                : "Đã tải " + products.size() + " sản phẩm đang kinh doanh.");
    }

    private List<Product> parseProducts(String response) {
        List<Product> products = new ArrayList<>();
        Matcher matcher = PRODUCT_PATTERN.matcher(response);
        while (matcher.find()) {
            try {
                products.add(new Product(
                        Integer.parseInt(matcher.group(1)),
                        matcher.group(2),
                        matcher.group(3),
                        matcher.group(4),
                        new BigDecimal(matcher.group(5)),
                        Integer.parseInt(matcher.group(6)),
                        Integer.parseInt(matcher.group(7)),
                        Integer.parseInt(matcher.group(8))));
            } catch (NumberFormatException exception) {
                appendProtocol("Bỏ qua một bản ghi sản phẩm không hợp lệ.");
            }
        }
        return products;
    }

    private Product selectedProduct() {
        int viewRow = productTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int row = productTable.convertRowIndexToModel(viewRow);
        return new Product(
                Integer.parseInt(productModel.getValueAt(row, 0).toString()),
                productModel.getValueAt(row, 1).toString(),
                productModel.getValueAt(row, 2).toString(),
                productModel.getValueAt(row, 3).toString(),
                BigDecimal.ZERO,
                Integer.parseInt(productModel.getValueAt(row, 5).toString()),
                Integer.parseInt(productModel.getValueAt(row, 6).toString()),
                0);
    }

    private void updateProductStock(int productId, int stock) {
        for (int row = 0; row < productModel.getRowCount(); row++) {
            if (Integer.parseInt(productModel.getValueAt(row, 0).toString()) == productId) {
                productModel.setValueAt(stock, row, 5);
                break;
            }
        }
    }

    private void updateSelectedProduct() {
        Product product = selectedProduct();
        if (product != null) {
            selectedProductStatus.setText("Đang chọn: " + product.name + " | tồn "
                    + product.stock + " | mức tối thiểu " + product.minimumStock);
        }
        boolean selected = connection != null && product != null;
        stockButton.setEnabled(selected);
        buyButton.setEnabled(selected);
        simulateButton.setEnabled(selected);
    }

    private void setSocketControlsEnabled(boolean enabled) {
        disconnectButton.setEnabled(enabled);
        hostField.setEnabled(!enabled);
        portField.setEnabled(!enabled);
        for (JButton button : socketButtons) {
            button.setEnabled(enabled);
        }
        boolean selected = enabled && productTable.getSelectedRow() >= 0;
        stockButton.setEnabled(selected);
        buyButton.setEnabled(selected);
        simulateButton.setEnabled(selected);
    }

    private void appendProtocol(String line) {
        SwingUtilities.invokeLater(() -> {
            String current = protocolLog.getText();
            String[] lines = current.isEmpty() ? new String[0] : current.split("\\R");
            int limit = (Integer) historyLimit.getValue();
            StringBuilder updated = new StringBuilder();
            int first = Math.max(0, lines.length - limit + 1);
            for (int i = first; i < lines.length; i++) {
                if (!lines[i].isEmpty()) {
                    updated.append(lines[i]).append(System.lineSeparator());
                }
            }
            updated.append('[').append(LocalTime.now().format(CLOCK)).append("] ").append(line);
            protocolLog.setText(updated.toString());
            protocolLog.setCaretPosition(protocolLog.getDocument().getLength());
        });
    }

    private void showCommandResult(String response) {
        commandOutput.setText(formatResponse(response));
        commandOutput.setCaretPosition(0);
    }

    private String formatCommand(String command) {
        String[] parts = command.trim().split("\\s+");
        if (parts.length == 0) {
            return "Lệnh trống";
        }
        return switch (parts[0].toUpperCase(Locale.ROOT)) {
            case "PING" -> "Kiểm tra máy chủ";
            case "STATS" -> "Xem thống kê kho";
            case "LIST_PRODUCT" -> "Tải danh sách sản phẩm";
            case "TRA_CUU" -> parts.length > 1
                    ? "Kiểm tra tồn kho sản phẩm mã " + parts[1] : "Kiểm tra tồn kho";
            case "MUA" -> parts.length > 2
                    ? "Đặt mua sản phẩm mã " + parts[1] + ", số lượng " + parts[2]
                    : "Đặt mua sản phẩm";
            case "QUIT", "THOAT" -> "Ngắt kết nối";
            default -> "Thao tác kiểm tra";
        };
    }

    private String formatResponse(String response) {
        if (response == null || response.isBlank()) {
            return "Máy chủ không gửi phản hồi.";
        }
        if (response.startsWith("OK|PONG|")) {
            return "Máy chủ hoạt động bình thường. " + formatThread(response);
        }
        if (response.startsWith("STATS|")) {
            return "Sản phẩm đang kinh doanh: " + fieldInt(response, "SAN_PHAM=")
                    + " | Tổng hàng trong kho: " + fieldInt(response, "TONG_TON=")
                    + " | Kết nối đang xử lý: " + fieldInt(response, "CLIENT_DANG_KET_NOI=")
                    + " | " + formatThread(response);
        }
        if (response.startsWith("LIST_PRODUCT|") || response.startsWith("LOW_STOCK|")) {
            List<Product> products = parseProducts(response);
            if (products.isEmpty()) {
                return response.contains("Chưa có sản phẩm.")
                        ? "Hiện chưa có sản phẩm đang kinh doanh."
                        : "Không có sản phẩm phù hợp.";
            }
            NumberFormat currency = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
            StringBuilder result = new StringBuilder("Danh sách sản phẩm:");
            for (Product product : products) {
                result.append(System.lineSeparator())
                        .append("Mã ").append(product.id).append(" — ").append(product.name)
                        .append(" | Mã mẫu: ").append(product.model)
                        .append(" | Thương hiệu: ").append(product.brand)
                        .append(" | Giá: ").append(currency.format(product.price)).append(" đồng")
                        .append(" | Tồn: ").append(product.stock)
                        .append(" | Tồn tối thiểu: ").append(product.minimumStock)
                        .append(" | Bảo hành: ").append(product.warrantyMonths).append(" tháng");
            }
            return result.toString();
        }
        Matcher stockQuery = Pattern.compile("TON_KHO\\s+(\\d+)\\s+(\\d+)").matcher(response);
        if (stockQuery.matches()) {
            return "Sản phẩm mã " + stockQuery.group(1) + " còn " + stockQuery.group(2) + " sản phẩm.";
        }
        if (response.startsWith("MUA_THANH_CONG")) {
            return "Đặt mua thành công: " + fieldInt(response, "SL=") + " sản phẩm."
                    + " Mã sản phẩm: " + fieldInt(response, "SP=")
                    + " | Tồn kho còn: " + fieldInt(response, "TON=")
                    + " | " + formatThread(response);
        }
        if (response.startsWith("MUA_THAT_BAI")) {
            return "Không đủ hàng trong kho. Hiện còn " + fieldInt(response, "TON=")
                    + " sản phẩm. " + formatThread(response);
        }
        if ("TAM_BIET".equals(response)) {
            return "Đã ngắt kết nối khỏi máy chủ kho.";
        }
        if (response.startsWith("LOI")) {
            if (response.contains("khong hop le")) {
                return "Máy chủ từ chối lệnh: nội dung lệnh không hợp lệ.";
            }
            if (response.contains("Cu phap")) {
                return "Máy chủ từ chối lệnh: cú pháp chưa đúng.";
            }
            if (response.contains("so nguyen")) {
                return "Máy chủ từ chối lệnh: mã sản phẩm và số lượng phải là số nguyên.";
            }
            return "Máy chủ từ chối yêu cầu. Vui lòng kiểm tra sản phẩm và số lượng.";
        }
        return "Máy chủ phản hồi: " + response;
    }

    private String formatThread(String response) {
        return humanThreadName(fieldText(response, "LUONG="));
    }

    private static String humanThreadName(String threadName) {
        if (threadName == null || threadName.isBlank()) {
            return "Luồng xử lý chưa xác định.";
        }
        String id = threadName.replaceFirst("^socket-worker-", "");
        return "Luồng xử lý số " + id;
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "Kiểm thử kho điện máy", JOptionPane.WARNING_MESSAGE);
    }

    private static String rootMessage(Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        if (message.contains("Connection refused")) {
            return "Không kết nối được; hãy kiểm tra máy chủ kho và cổng đã nhập.";
        }
        if (message.contains("Read timed out")) {
            return "Máy chủ kho không phản hồi trong thời gian chờ.";
        }
        if (cause.getClass().getSimpleName().equals("UnknownHostException")) {
            return "Không tìm thấy máy chủ theo tên đã nhập.";
        }
        return message;
    }

    private static Integer fieldInt(String response, String name) {
        String value = fieldText(response, name);
        try {
            return value == null ? null : Integer.valueOf(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String fieldText(String response, String name) {
        for (String token : response.split("\\s+")) {
            if (token.startsWith(name)) {
                return token.substring(name.length());
            }
        }
        return null;
    }

    private static final class SocketConnection implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader reader;
        private final PrintWriter writer;

        private SocketConnection(String host, int port) throws IOException {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            String greeting = reader.readLine();
            if (greeting == null || !greeting.startsWith("CHAO MUNG")) {
                closeSilently();
                throw new IOException("Máy chủ kho không gửi lời chào hợp lệ.");
            }
        }

        private synchronized String send(String command) throws IOException {
            writer.println(command);
            if (writer.checkError()) {
                throw new IOException("Không gửi được yêu cầu tới máy chủ kho.");
            }
            String response = reader.readLine();
            if (response == null) {
                throw new IOException("Máy chủ kho đã đóng kết nối.");
            }
            return response;
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }

        private void closeSilently() {
            try {
                close();
            } catch (IOException ignored) {
            }
        }
    }

    private static final class Product {
        private final int id;
        private final String name;
        private final String model;
        private final String brand;
        private final BigDecimal price;
        private final int stock;
        private final int minimumStock;
        private final int warrantyMonths;

        private Product(int id, String name, String model, String brand, BigDecimal price,
                int stock, int minimumStock, int warrantyMonths) {
            this.id = id;
            this.name = name;
            this.model = model;
            this.brand = brand;
            this.price = price;
            this.stock = stock;
            this.minimumStock = minimumStock;
            this.warrantyMonths = warrantyMonths;
        }
    }

    private static final class ConnectResult {
        private final SocketConnection connection;
        private final String ping;
        private final String products;

        private ConnectResult(SocketConnection connection, String ping, String products) {
            this.connection = connection;
            this.ping = ping;
            this.products = products;
        }
    }

    private static final class SimulationResult {
        private final String buyer;
        private final String message;
        private final String threadName;
        private final Integer stock;
        private final String response;
        private final boolean success;
        private final boolean connectionError;

        private SimulationResult(String buyer, String message, String threadName,
                Integer stock, String response, boolean success, boolean connectionError) {
            this.buyer = buyer;
            this.message = message;
            this.threadName = threadName == null ? "—" : threadName;
            this.stock = stock;
            this.response = response;
            this.success = success;
            this.connectionError = connectionError;
        }

        private static SimulationResult connectionError(String buyer, String message) {
            return new SimulationResult(buyer, "Lỗi kết nối: " + message, "—",
                    null, null, false, true);
        }
    }

    private static final class SimulationSummary {
        private final int successes;
        private final int rejected;
        private final int errors;

        private SimulationSummary(int successes, int rejected, int errors) {
            this.successes = successes;
            this.rejected = rejected;
            this.errors = errors;
        }
    }
}
