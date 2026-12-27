package dev.rsems.plexportsettingsmanager;

import dev.rsems.plexportsettingsmanager.ConfigChoices.Entry;
import dev.rsems.plexportsettingsmanager.ConfigChoices.Group;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.ResourceBundle;
import java.util.function.Consumer;

/**
 * Lets the user pick the PhotoLab settings to open, or to compare with the open ones.
 * "Other file…" is for picking a file instead.
 */
class ConfigChooserDialog extends Dialog<ButtonType> {

    private static final double MAX_LIST_HEIGHT = 320;

    private final ResourceBundle resources;
    private final ConfigChoices choices;
    private final boolean compare;
    private final VBox list = new VBox(6);
    private final ScrollPane scroller = new ScrollPane(list);
    private final ToggleGroup selection = new ToggleGroup();
    private final ButtonType okButton;
    private final ButtonType otherButton;

    /** @param openName the open PhotoLab settings to compare with, or null if some should be opened */
    ConfigChooserDialog(Window owner, ResourceBundle resources, ConfigChoices choices, String openName) {
        this.resources = resources;
        this.choices = choices;
        this.compare = openName != null;
        initOwner(owner);
        setTitle(text(compare ? "dialog.compare.title" : "dialog.open.title"));

        list.setPadding(new Insets(4, 12, 8, 12));
        scroller.setFitToWidth(true);
        scroller.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroller.setMaxHeight(Double.MAX_VALUE);

        VBox content = new VBox(10);
        content.setPadding(new Insets(14, 12, 6, 12));
        if (compare) {
            Label open = new Label(openName);
            open.setStyle("-fx-font-weight: bold;");
            GridPane grid = new GridPane();
            grid.setHgap(10);
            grid.addRow(0, new Label(text("dialog.compare.open")), open);
            content.getChildren().addAll(grid, new Label(text("dialog.compare.with")));
        } else {
            content.getChildren().add(new Label(text("dialog.open.header")));
        }
        content.getChildren().add(scroller);
        VBox.setVgrow(scroller, Priority.ALWAYS);

        CheckBox older = new CheckBox(text("dialog.choose.older"));
        if (choices.hasOlder()) content.getChildren().add(older);
        older.selectedProperty().addListener((obs, was, show) -> {
            fill(show, selected());
            getDialogPane().getScene().getWindow().sizeToScene();
        });
        getDialogPane().setContent(content);
        getDialogPane().setMinWidth(Region.USE_PREF_SIZE);

        okButton = new ButtonType(text(compare ? "dialog.compare.button" : "dialog.open.button"),
                ButtonBar.ButtonData.OK_DONE);
        otherButton = new ButtonType(text("dialog.open.otherButton"), ButtonBar.ButtonData.LEFT);
        getDialogPane().getButtonTypes().addAll(otherButton, ButtonType.CANCEL, okButton);
        getDialogPane().lookupButton(okButton).disableProperty().bind(selection.selectedToggleProperty().isNull());

        fill(false, choices.preferred().orElse(null));
        // later, because the dialog focuses its default button after this
        setOnShown(e -> Platform.runLater(() -> {
            if (selection.getSelectedToggle() instanceof RadioButton b) b.requestFocus();
        }));
        // Enter confirms, wherever the focus is in the list
        list.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                e.consume();
                confirm();
            }
        });
    }

    /** Shows the dialog and calls one of the two, or none if it was cancelled. */
    void choose(Consumer<PhotoLabConfig> onSelect, Runnable onOther) {
        ButtonType pressed = ModalDialog.showAndWait(this).orElse(ButtonType.CANCEL);
        if (pressed == otherButton) {
            onOther.run();
        } else if (pressed == okButton && selected() != null) {
            onSelect.accept(selected().config());
        }
    }

    private void confirm() {
        ((Button) getDialogPane().lookupButton(okButton)).fire();
    }

    private Entry selected() {
        Toggle toggle = selection.getSelectedToggle();
        return toggle == null ? null : (Entry) toggle.getUserData();
    }

    /** Shows the entries below a heading for each group, and selects {@code select} if it is among them. */
    private void fill(boolean withOlder, Entry select) {
        List<Entry> entries = choices.entries(withOlder);
        Entry toSelect = entries.contains(select) ? select : choices.preferred().orElse(null);
        selection.getToggles().clear();
        list.getChildren().clear();
        Group group = null;
        for (Entry entry : entries) {
            if (entry.group() != group) {
                group = entry.group();
                Label heading = new Label(heading(group));
                heading.setStyle("-fx-font-weight: bold;");
                heading.setPadding(new Insets(list.getChildren().isEmpty() ? 4 : 8, 0, 0, 0));
                list.getChildren().add(heading);
            }
            RadioButton button = new RadioButton(entry.name());
            button.setUserData(entry);
            button.setToggleGroup(selection);
            button.setSelected(entry.equals(toSelect));
            button.setPadding(new Insets(0, 0, 0, 10));
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) confirm();
            });
            list.getChildren().add(button);
        }
        // About one line per entry; more than that is scrolled
        scroller.setPrefViewportHeight(Math.min(MAX_LIST_HEIGHT, list.getChildren().size() * 25 + 12));
        Platform.runLater(this::scrollToSelection);
    }

    private void scrollToSelection() {
        double hidden = list.getHeight() - scroller.getViewportBounds().getHeight();
        if (hidden > 0 && selection.getSelectedToggle() instanceof RadioButton b) {
            double top = b.getBoundsInParent().getCenterY() - scroller.getViewportBounds().getHeight() / 2;
            scroller.setVvalue(Math.clamp(top / hidden, 0, 1));
        }
    }

    private String heading(Group group) {
        String heading = text(switch (group) {
            case SYSTEM -> "dialog.choose.system";
            case PARTITION -> "dialog.choose.partition";
            case BACKUP -> "dialog.choose.backup";
        });
        return compare && choices.isImportOnly(group) ? heading + " " + text("dialog.choose.importOnly") : heading;
    }

    private String text(String key) { return resources.getString(key); }
}
