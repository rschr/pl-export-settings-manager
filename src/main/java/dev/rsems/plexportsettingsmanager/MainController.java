package dev.rsems.plexportsettingsmanager;

import dev.rsems.plexportsettingsmanager.ConfigComparison.Plan;
import dev.rsems.plexportsettingsmanager.ConfigComparison.Row;
import dev.rsems.plexportsettingsmanager.ConfigComparison.Side;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

/**
 * The main window: the settings of the open file, and next to them those of a second file while
 * comparing. Only the open file can be edited; both can be changed by copying settings.
 */
public class MainController {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_NAMES = 10;
    /** Width that comparing needs. */
    private static final double COMPARE_WIDTH = 940;

    // ── FXML fields ──────────────────────────────────────────────────────────

    @FXML private ResourceBundle resources;
    @FXML private Button compareButton;
    @FXML private Button closeCompareButton;
    @FXML private TableView<Row> table;
    @FXML private TableColumn<Row, Row> leftColumn;
    @FXML private TableColumn<Row, Row> arrowColumn;
    @FXML private TableColumn<Row, Row> rightColumn;
    @FXML private Button moveUpButton;
    @FXML private Button moveDownButton;
    @FXML private Button removeButton;
    @FXML private HBox   compareBar;
    @FXML private Button copyAllLeftButton;
    @FXML private Button copyAllRightButton;
    @FXML private Label  summaryLabel;
    @FXML private Button restoreButton;
    @FXML private Button revertButton;
    @FXML private Button saveButton;
    @FXML private Label  statusLabel;

    // ── State ─────────────────────────────────────────────────────────────────

    /** The open file and the one it is compared with; null as long as no file is open. */
    private ConfigComparison comparison;
    private final Map<Side, String> labels = new EnumMap<>(Side.class);
    private final Map<Side, Label> headers = new EnumMap<>(Side.class);
    /** Window width to return to after comparing. */
    private double normalWidth;

    // ── Initialization ────────────────────────────────────────────────────────

    @FXML
    @SuppressWarnings("deprecation")
    public void initialize() {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label(""));
        setupColumn(leftColumn, Side.LEFT);
        setupColumn(rightColumn, Side.RIGHT);
        arrowColumn.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue()));
        arrowColumn.setCellFactory(col -> new ArrowCell());
        table.getSelectionModel().selectedItemProperty().addListener((obs, old, row) -> updateEditButtons());
        refresh(null);
    }

    private void setupColumn(TableColumn<Row, Row> column, Side side) {
        Label header = new Label();
        headers.put(side, header);
        column.setGraphic(header);
        column.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue()));
        column.setCellFactory(col -> new SettingCell(side,
                row -> comparison.isComparing() ? !row.isIdentical() : row.get(side).isModified(),
                this::showSettingInfoDialog,
                (setting, name) -> {
                    comparison.rename(setting, name);
                    setStatus("");
                    refresh(setting);
                    table.requestFocus();
                },
                () -> setStatus(text("status.illegalChar"))));
    }

    /** The buttons to copy a setting to the left or to the right, as far as that is possible. */
    private class ArrowCell extends TableCell<Row, Row> {
        private final Button toLeft = new Button("\u2190");
        private final Button toRight = new Button("\u2192");
        private final HBox box = new HBox(4, toLeft, toRight);

        ArrowCell() {
            setAlignment(Pos.CENTER);
            box.setAlignment(Pos.CENTER);
            toLeft.setOnAction(e -> onCopy(getItem(), Side.LEFT));
            toRight.setOnAction(e -> onCopy(getItem(), Side.RIGHT));
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null || row.isIdentical()) {
                setGraphic(null);
                return;
            }
            toLeft.setVisible(row.right() != null && comparison.canCopyTo(Side.LEFT));
            toRight.setVisible(row.left() != null && comparison.canCopyTo(Side.RIGHT));
            setGraphic(box);
        }
    }

    // ── Opening files ─────────────────────────────────────────────────────────

    @FXML
    private void onOpen() {
        if (comparison != null && comparison.isModified(Side.LEFT) && !confirmDiscard()) return;
        choose("dialog.open.title", "dialog.open.header", PhotoLabConfig.findAll(), null)
                .ifPresent(c -> openLeft(c.file(), c.label()));
    }

    /** Opens a user.config and shows it as {@code label}. */
    void openLeft(Path file, String label) {
        try {
            if (comparison == null) {
                comparison = new ConfigComparison(file);
            } else {
                if (comparison.isComparing() && Files.isSameFile(file, comparison.file(Side.RIGHT))) {
                    if (comparison.isModified(Side.RIGHT) && !confirmDiscard()) return;
                    comparison.closeRight();
                }
                comparison.open(Side.LEFT, file);
            }
        } catch (Exception e) {
            showError("error.load.title", e);
            return;
        }
        labels.put(Side.LEFT, label);
        setStatus(format("status.loaded", comparison.rows().stream().filter(r -> r.left() != null).count(),
                comparison.format(Side.LEFT).label())
                + (comparison.isWritable(Side.LEFT) ? "" : " " + text("status.readOnly")));
        refresh(null);
        showConversionNotes();
    }

    @FXML
    private void onCompare() {
        if (comparison.isModified(Side.RIGHT) && !confirmDiscard()) return;
        List<PhotoLabConfig> found = PhotoLabConfig.findAll();
        Path open = comparison.file(Side.LEFT);
        // Preselect another installation than that of the open file
        Path installation = found.stream().filter(c -> c.file().equals(open))
                .map(PhotoLabConfig::installationDir).findFirst().orElse(null);
        Path preferred = found.stream().map(PhotoLabConfig::installationDir)
                .filter(d -> !d.equals(installation)).findFirst().orElse(null);
        choose("dialog.compare.title", "dialog.compare.header",
                found.stream().filter(c -> !c.file().equals(open)).toList(), preferred)
                .ifPresent(c -> openRight(c.file(), c.label()));
    }

    /** Compares the open file with another one. */
    void openRight(Path file, String label) {
        try {
            if (Files.isSameFile(file, comparison.file(Side.LEFT))) {
                showError("dialog.compare.title", text("compare.sameFile"));
                return;
            }
            comparison.open(Side.RIGHT, file);
        } catch (Exception e) {
            showError("error.load.title", e);
            return;
        }
        labels.put(Side.RIGHT, label);
        setStatus(directionHint());
        refresh(selected());
        showConversionNotes();
    }

    @FXML
    private void onCloseCompare() {
        if (comparison.isModified(Side.RIGHT) && !confirmDiscard()) return;
        comparison.closeRight();
        setStatus("");
        refresh(selected());
    }

    /** A user.config chosen by the user, and how to show it. */
    private record Choice(Path file, String label) {}

    /**
     * Lets the user choose one of {@code configs}, or any file with the "Other…" button.
     * A single config is taken without asking; without any, only the file chooser is shown.
     */
    private Optional<Choice> choose(String titleKey, String headerKey,
                                    List<PhotoLabConfig> configs, Path preferredInstallation) {
        PhotoLabConfig[] chosen = {null};
        boolean[] wantsChooser = {configs.isEmpty()};
        if (configs.size() == 1) {
            chosen[0] = configs.getFirst();
        } else if (configs.size() > 1) {
            new ConfigChooserDialog(window(), resources, text(titleKey), text(headerKey),
                    configs, preferredInstallation)
                    .choose(c -> chosen[0] = c, () -> wantsChooser[0] = true);
        }
        if (wantsChooser[0]) {
            return Optional.ofNullable(showFileChooser(text(titleKey)))
                    .map(f -> new Choice(f.toPath(), f.getPath()));
        }
        return Optional.ofNullable(chosen[0]).map(c -> new Choice(c.file(), c.label()));
    }

    // ── Editing the open file ─────────────────────────────────────────────────

    private OutputSetting selected() {
        Row row = table.getSelectionModel().getSelectedItem();
        return row == null ? null : row.left();
    }

    @FXML
    private void onMoveUp() { move(-1); }

    @FXML
    private void onMoveDown() { move(1); }

    private void move(int direction) {
        OutputSetting setting = selected();
        if (setting == null || !comparison.canMove(setting, direction)) return;
        comparison.move(setting, direction);
        setStatus("");
        refresh(setting);
    }

    @FXML
    private void onRemove() {
        OutputSetting setting = selected();
        if (setting == null || !confirm(text("dialog.remove.title"),
                format("dialog.remove.header", setting.getOutputName()), text("dialog.remove.content"))) {
            return;
        }
        int index = table.getSelectionModel().getSelectedIndex();
        comparison.remove(setting);
        setStatus("");
        refresh(null);
        if (!table.getItems().isEmpty()) {
            table.getSelectionModel().select(Math.min(index, table.getItems().size() - 1), leftColumn);
        }
    }

    // ── Copying ───────────────────────────────────────────────────────────────

    private void onCopy(Row row, Side target) {
        if (row == null) return;
        if (row.isComplete()) {
            String header = format(target == Side.LEFT ? "compare.overwrite.left" : "compare.overwrite.right",
                    row.get(target).getOutputName());
            if (!confirmDifferences(header, row.differences())) return;
        }
        comparison.copy(row, target);
        setStatus("");
        refresh(selected());
    }

    @FXML
    private void onCopyAllLeft() { copyAll(Side.LEFT); }

    @FXML
    private void onCopyAllRight() { copyAll(Side.RIGHT); }

    private void copyAll(Side target) {
        boolean left = target == Side.LEFT;
        Label description = new Label();
        description.setWrapText(true);
        CheckBox mirror = new CheckBox(text(left ? "compare.mirror.left" : "compare.mirror.right"));
        mirror.setWrapText(true);
        VBox content = new VBox(14, description, mirror);
        content.setPrefWidth(480);

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.initOwner(window());
        alert.setTitle(text("dialog.compare.title"));
        alert.setHeaderText(format(left ? "compare.confirm.left" : "compare.confirm.right", labels.get(target)));
        alert.getDialogPane().setContent(content);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        Node ok = alert.getDialogPane().lookupButton(ButtonType.OK);
        Runnable update = () -> {
            Plan plan = comparison.plan(target, mirror.isSelected());
            description.setText(describe(plan));
            ok.setDisable(plan.isEmpty());
            Window dialog = alert.getDialogPane().getScene().getWindow();
            if (dialog != null) dialog.sizeToScene();
        };
        mirror.selectedProperty().addListener((obs, old, on) -> update.run());
        update.run();

        if (ModalDialog.showAndWait(alert).orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        comparison.copyAll(target, mirror.isSelected());
        setStatus("");
        refresh(selected());
    }

    private String describe(Plan plan) {
        List<String> lines = new ArrayList<>();
        addNames(lines, "compare.plan.overwritten", plan.overwritten());
        addNames(lines, "compare.plan.added", plan.added());
        addNames(lines, "compare.plan.removed", plan.removed());
        if (plan.reordered()) lines.add(text("compare.plan.reordered"));
        return lines.isEmpty() ? text("compare.plan.nothing") : String.join("\n", lines);
    }

    private void addNames(List<String> lines, String key, List<String> names) {
        if (names.isEmpty()) return;
        String list = String.join(", ", names.subList(0, Math.min(names.size(), MAX_NAMES)));
        lines.add(format(key, names.size()) + " " + list + (names.size() > MAX_NAMES ? ", \u2026" : ""));
    }

    // ── Saving ────────────────────────────────────────────────────────────────

    @FXML
    private void onSave() {
        try {
            comparison.save();
            setStatus(format("status.saved", LocalTime.now().format(TIME_FMT)));
        } catch (Exception e) {
            showError("error.save.title", e);
        }
        refresh(selected());
    }

    @FXML
    private void onRevert() {
        if (!confirm(text("dialog.revert.title"), text("dialog.revert.header"), text("dialog.revert.content"))) {
            return;
        }
        try {
            comparison.reload();
            setStatus(text("status.reverted"));
        } catch (Exception e) {
            showError("error.load.title", e);
        }
        refresh(null);
    }

    @FXML
    private void onRestoreBackup() {
        File selected = showFileChooser(text("dialog.restore.chooserTitle"));
        if (selected == null) return;

        String name = selected.getName();
        if (!name.startsWith("user.config") && !confirm(text("dialog.restore.unexpectedTitle"),
                format("dialog.restore.unexpectedHeader", name), text("dialog.restore.unexpectedContent"))) {
            return;
        }
        if (!confirm(text("dialog.restore.confirmTitle"),
                format("dialog.restore.confirmHeader", name), text("dialog.restore.confirmContent"))) {
            return;
        }
        try {
            comparison.restore(selected.toPath());
            setStatus(format("status.restored", name, LocalTime.now().format(TIME_FMT)));
        } catch (Exception e) {
            showError("error.restore.title", e);
        }
        refresh(null);
    }

    public void handleCloseRequest(WindowEvent event) {
        if (comparison != null && comparison.isModified() && !confirm(text("dialog.exit.title"),
                text("dialog.exit.header"), text("dialog.exit.content"))) {
            event.consume();
        }
    }

    // ── Display ───────────────────────────────────────────────────────────────

    /** Shows the current state and selects the given setting of the open file, if there is one. */
    private void refresh(OutputSetting select) {
        boolean open = comparison != null;
        boolean comparing = open && comparison.isComparing();
        table.getItems().setAll(open ? comparison.rows() : List.of());
        for (Side side : Side.values()) {
            boolean shown = side == Side.LEFT ? open : comparing;
            headers.get(side).setText(!shown ? ""
                    : (comparison.isModified(side) ? "* " : "") + labels.get(side));
            headers.get(side).setTooltip(shown ? new Tooltip(comparison.file(side).toString()) : null);
        }
        table.getSelectionModel().clearSelection();
        for (int i = 0; select != null && i < table.getItems().size(); i++) {
            // with the column, so that the name can be edited by pressing Enter
            if (table.getItems().get(i).left() == select) table.getSelectionModel().select(i, leftColumn);
        }
        table.setEditable(open && comparison.isWritable(Side.LEFT));

        showCompare(comparing);
        compareButton.setDisable(!open);
        restoreButton.setDisable(!open);
        saveButton.setDisable(!open || !comparison.isModified());
        revertButton.setDisable(!open || !comparison.isModified());
        updateEditButtons();
        if (comparing) {
            copyAllLeftButton.setDisable(!comparison.canCopyTo(Side.LEFT)
                    || comparison.plan(Side.LEFT, true).isEmpty());
            copyAllRightButton.setDisable(!comparison.canCopyTo(Side.RIGHT)
                    || comparison.plan(Side.RIGHT, true).isEmpty());
            Plan plan = comparison.plan(Side.RIGHT, true);
            summaryLabel.setText(plan.isEmpty() ? text("compare.summary.identical")
                    : format("compare.summary", plan.overwritten().size(), plan.added().size(), plan.removed().size())
                            + (plan.reordered() ? " " + text("compare.summary.order") : ""));
        }
    }

    /** Shows or hides everything that is only needed while comparing, and adapts the window width. */
    private void showCompare(boolean comparing) {
        if (rightColumn.isVisible() == comparing) return;
        if (comparing) rightColumn.setPrefWidth(leftColumn.getWidth());  // so that both get the same width
        arrowColumn.setVisible(comparing);
        rightColumn.setVisible(comparing);
        for (Node node : List.of(compareBar, closeCompareButton)) {
            node.setVisible(comparing);
            node.setManaged(comparing);
        }
        if (table.getScene() == null || !(window() instanceof Stage stage) || stage.isMaximized()) return;
        if (comparing) {
            normalWidth = stage.getWidth();
            if (normalWidth < COMPARE_WIDTH) stage.setWidth(COMPARE_WIDTH);
        } else if (Math.abs(stage.getWidth() - COMPARE_WIDTH) < 20 && normalWidth > 0) {
            stage.setWidth(normalWidth);  // unless the user has changed the width
        }
    }

    private void updateEditButtons() {
        OutputSetting setting = selected();
        boolean editable = setting != null && comparison.isWritable(Side.LEFT);
        moveUpButton.setDisable(!editable || !comparison.canMove(setting, -1));
        moveDownButton.setDisable(!editable || !comparison.canMove(setting, 1));
        removeButton.setDisable(!editable);
    }

    /** Why settings can only be copied in one direction or not at all, or an empty text. */
    private String directionHint() {
        List<String> hints = new ArrayList<>();
        if (!comparison.isWritable(Side.LEFT)) hints.add(text("compare.readOnly.left"));
        if (!comparison.isWritable(Side.RIGHT)) hints.add(text("compare.readOnly.right"));
        SettingsFormat left = comparison.format(Side.LEFT);
        SettingsFormat right = comparison.format(Side.RIGHT);
        if (left.isBefore(right)) hints.add(format("compare.newer.right", right.label(), left.label()));
        if (right.isBefore(left)) hints.add(format("compare.newer.left", left.label(), right.label()));
        return String.join(" ", hints);
    }

    // ── Dialogs ───────────────────────────────────────────────────────────────

    /** Tells the user which settings lose something when they are copied to a newer format. */
    private void showConversionNotes() {
        Map<SettingsConverter.Note, List<String>> notes = comparison.conversionNotes();
        if (notes.isEmpty()) return;
        String content = notes.entrySet().stream()
                .map(e -> text(e.getKey().messageKey()) + "\n"
                        + String.join("\n", e.getValue().stream().map(n -> "  \u2022 " + n).toList()))
                .collect(Collectors.joining("\n\n"));
        show(Alert.AlertType.WARNING, text("dialog.compare.title"), text("compare.notes.header"), content);
    }

    private boolean confirmDifferences(String header, List<String[]> differences) {
        Dialog<ButtonType> dialog = tableDialog(text("compare.differences.title"), header, differences,
                List.of(text("settingInfo.col.property"), text("compare.left"), text("compare.right")), 700);
        ButtonType overwrite = new ButtonType(text("compare.overwrite.button"), ButtonType.OK.getButtonData());
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, overwrite);
        return ModalDialog.showAndWait(dialog).filter(b -> b == overwrite).isPresent();
    }

    private void showSettingInfoDialog(OutputSetting setting) {
        Dialog<ButtonType> dialog = tableDialog(text("settingInfo.dialog.title"),
                format("settingInfo.dialog.header", setting.getOutputName()), setting.getAllProperties(),
                List.of(text("settingInfo.col.property"), text("settingInfo.col.value")), 560);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ModalDialog.showAndWait(dialog);
    }

    /** A resizable dialog without buttons that shows {@code rows} in a table. */
    @SuppressWarnings("deprecation")
    private Dialog<ButtonType> tableDialog(String title, String header, List<String[]> rows,
                                           List<String> columns, double width) {
        TableView<String[]> content = new TableView<>();
        content.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        content.setFixedCellSize(26);
        for (int i = 0; i < columns.size(); i++) {
            int index = i;
            TableColumn<String[], String> column = new TableColumn<>(columns.get(i));
            column.setSortable(false);
            column.setCellValueFactory(cd -> new ReadOnlyStringWrapper(cd.getValue()[index]));
            content.getColumns().add(column);
        }
        content.getItems().addAll(rows);
        // header ≈ 32px + fixed-cell rows + 8px padding to avoid a spurious scrollbar
        content.setPrefHeight(Math.clamp(rows.size() * 26 + 40, 120, 400));
        content.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setResizable(true);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setMinWidth(480);
        dialog.getDialogPane().setPrefWidth(width);
        return dialog;
    }

    private File showFileChooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter(text("dialog.open.filterDesc"), "*"));
        if (comparison != null) {
            chooser.setInitialDirectory(comparison.file(Side.LEFT).toAbsolutePath().getParent().toFile());
        }
        return chooser.showOpenDialog(window());
    }

    private boolean confirmDiscard() {
        return confirm(text("dialog.exit.title"), text("dialog.revert.header"), text("dialog.exit.content"));
    }

    private boolean confirm(String title, String header, String content) {
        return show(Alert.AlertType.CONFIRMATION, title, header, content) == ButtonType.OK;
    }

    private void showError(String titleKey, Exception e) {
        showError(titleKey, String.valueOf(e.getMessage()));
    }

    private void showError(String titleKey, String message) {
        show(Alert.AlertType.ERROR, text(titleKey), text(titleKey), message);
    }

    private ButtonType show(Alert.AlertType type, String title, String header, String content) {
        Alert alert = new Alert(type, content);
        alert.initOwner(window());
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        return ModalDialog.showAndWait(alert).orElse(ButtonType.CANCEL);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Window window() { return table.getScene().getWindow(); }

    private void setStatus(String message) { statusLabel.setText(message); }

    private String text(String key) { return resources.getString(key); }

    private String format(String key, Object... args) { return MessageFormat.format(text(key), args); }
}
