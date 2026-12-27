package dev.rsems.plexportsettingsmanager;

import dev.rsems.plexportsettingsmanager.ConfigComparison.Row;
import dev.rsems.plexportsettingsmanager.ConfigComparison.Side;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Shows the setting of one side, with an info button unless there is one for the whole row.
 * The name can be edited if the column allows it.
 */
class SettingCell extends TableCell<Row, Row> {

    private static final int MAX_NAME_LENGTH = 50;
    private static final String ILLEGAL_CHARS = "\\/:*?\"<>|";

    private final Side side;
    private final Predicate<Row> bold;
    private final BiConsumer<OutputSetting, String> onRename;
    private final Runnable onIllegalChar;
    private final BooleanSupplier hasInfoButton;
    private final Button infoButton = createInfoButton();
    private TextField textField;

    SettingCell(Side side, Predicate<Row> bold, BooleanSupplier hasInfoButton, Consumer<OutputSetting> onInfo,
                BiConsumer<OutputSetting, String> onRename, Runnable onIllegalChar) {
        this.side = side;
        this.bold = bold;
        this.hasInfoButton = hasInfoButton;
        this.onRename = onRename;
        this.onIllegalChar = onIllegalChar;
        setAlignment(Pos.CENTER_LEFT);
        infoButton.setOnAction(e -> { if (setting() != null) onInfo.accept(setting()); });
    }

    static Button createInfoButton() {
        Button button = new Button("i");
        button.setStyle("-fx-background-radius: 1em; -fx-font-style: italic; -fx-font-weight: normal; "
                + "-fx-padding: 0; -fx-min-width: 22; -fx-min-height: 22; "
                + "-fx-max-width: 22; -fx-max-height: 22;");
        button.setFocusTraversable(false);
        return button;
    }

    private OutputSetting setting() {
        return isEmpty() || getItem() == null ? null : getItem().get(side);
    }

    @Override
    protected void updateItem(Row row, boolean empty) {
        super.updateItem(row, empty);
        show();
    }

    private void show() {
        OutputSetting setting = setting();
        if (setting != null && isEditing()) {
            setText(null);
            setGraphic(textField);
        } else {
            setText(setting == null ? null : setting.getOutputName());
            setGraphic(setting == null || !hasInfoButton.getAsBoolean() ? null : infoButton);
        }
        setStyle(setting != null && bold.test(getItem()) ? "-fx-font-weight: bold;" : "");
    }

    // ── Editing ───────────────────────────────────────────────────────────────

    @Override
    public void startEdit() {
        if (setting() == null) return;
        super.startEdit();
        if (!isEditing()) return;
        if (textField == null) createTextField();
        textField.setText(setting().getOutputName());
        show();
        textField.requestFocus();
        textField.selectAll();
    }

    @Override
    public void cancelEdit() {
        super.cancelEdit();
        show();
    }

    private void commit() {
        OutputSetting setting = setting();
        String name = textField.getText();
        cancelEdit();
        if (setting != null && !name.isBlank() && !name.equals(setting.getOutputName())) {
            onRename.accept(setting, name);
        }
    }

    private void createTextField() {
        textField = new TextField();
        textField.setTextFormatter(new TextFormatter<>(change -> {
            for (char c : change.getText().toCharArray()) {
                if (c < 32 || ILLEGAL_CHARS.indexOf(c) >= 0) {
                    onIllegalChar.run();
                    return null;
                }
            }
            if (change.getControlNewText().length() > MAX_NAME_LENGTH) return null;
            return change;
        }));
        // Consumed, so that the Enter key doesn't also reach the table
        textField.setOnAction(event -> {
            commit();
            event.consume();
        });
        textField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                cancelEdit();
                event.consume();
            }
        });
        textField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (wasFocused && !isFocused && isEditing()) commit();
        });
    }
}
