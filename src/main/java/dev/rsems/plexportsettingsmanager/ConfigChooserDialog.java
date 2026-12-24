package dev.rsems.plexportsettingsmanager;

import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Lets the user pick a PhotoLab installation and then one of its versions. The choice of the
 * installation is left out if there is only one. "Other…" is for picking a file instead.
 */
class ConfigChooserDialog extends Dialog<ButtonType> {

    private final ComboBox<PhotoLabConfig> versions = new ComboBox<>();
    private final ButtonType otherButton;

    /**
     * @param configs   the configs to choose from, not empty; the first of an installation is
     *                  the preselected version
     * @param preferred installation to preselect if there are configs from it, or null
     */
    ConfigChooserDialog(Window owner, ResourceBundle resources, String title, String header,
                        List<PhotoLabConfig> configs, Path preferred) {
        initOwner(owner);
        setTitle(title);
        setHeaderText(header);

        Map<Path, List<PhotoLabConfig>> byInstallation = new LinkedHashMap<>();
        for (PhotoLabConfig c : configs) {
            byInstallation.computeIfAbsent(c.installationDir(), d -> new ArrayList<>()).add(c);
        }

        versions.setConverter(display(PhotoLabConfig::versionLabel));
        ComboBox<List<PhotoLabConfig>> installations = new ComboBox<>();
        installations.setConverter(display(list -> list.getFirst().location()));
        installations.valueProperty().addListener((obs, old, list) -> {
            versions.getItems().setAll(list);
            versions.getSelectionModel().selectFirst();
        });
        installations.getItems().setAll(byInstallation.values());
        installations.setValue(byInstallation.getOrDefault(preferred, installations.getItems().getFirst()));

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(16, 10, 6, 10));
        ColumnConstraints wide = new ColumnConstraints(320, 320, Double.MAX_VALUE);
        wide.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(new ColumnConstraints(), wide);
        if (byInstallation.size() > 1) {
            addRow(grid, resources.getString("dialog.choose.installation"), installations);
        }
        addRow(grid, resources.getString("dialog.choose.version"), versions);
        getDialogPane().setContent(grid);

        otherButton = new ButtonType(
                resources.getString("dialog.open.otherButton"), ButtonBar.ButtonData.LEFT);
        getDialogPane().getButtonTypes().addAll(otherButton, ButtonType.CANCEL, ButtonType.OK);
        setOnShown(e -> (byInstallation.size() > 1 ? installations : versions).requestFocus());
    }

    /** Shows the dialog and calls one of the two, or none if it was cancelled. */
    void choose(Consumer<PhotoLabConfig> onSelect, Runnable onOther) {
        ButtonType pressed = ModalDialog.showAndWait(this).orElse(ButtonType.CANCEL);
        if (pressed == otherButton) {
            onOther.run();
        } else if (pressed == ButtonType.OK) {
            onSelect.accept(versions.getValue());
        }
    }

    private static void addRow(GridPane grid, String text, ComboBox<?> box) {
        box.setMaxWidth(Double.MAX_VALUE);
        grid.addRow(grid.getRowCount(), new Label(text), box);
    }

    private static <T> StringConverter<T> display(Function<T, String> toString) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) { return value == null ? "" : toString.apply(value); }
            @Override
            public T fromString(String text) { throw new UnsupportedOperationException(); }
        };
    }
}
