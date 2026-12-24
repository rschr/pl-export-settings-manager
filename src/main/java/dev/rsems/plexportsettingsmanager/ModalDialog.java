package dev.rsems.plexportsettingsmanager;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.scene.control.Dialog;
import javafx.scene.input.InputEvent;
import javafx.stage.Modality;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.Locale;
import java.util.Optional;

/**
 * Shows modal dialogs without making the main window jump on Linux.
 * <p>
 * For a modal dialog, JavaFX locks the owner window, and on Linux it does that by making it
 * non-resizable. Some window managers, such as Muffin of Linux Mint, then give it a different
 * frame, which moves the window by a few pixels until the dialog is closed. So on Linux, the
 * dialog is not modal for the system, and the input for the owner window is blocked here instead.
 */
final class ModalDialog {

    private static final boolean LINUX =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");

    private ModalDialog() {}

    /** Like {@link Dialog#showAndWait}. The dialog must have an owner. */
    static <T> Optional<T> showAndWait(Dialog<T> dialog) {
        if (!LINUX) return dialog.showAndWait();

        Window owner = dialog.getOwner();
        EventHandler<Event> block = Event::consume;
        ChangeListener<Boolean> passFocusOn = (obs, was, focused) -> {
            // later, because the window manager is still busy with focusing the owner
            if (focused) Platform.runLater(() -> {
                if (dialog.isShowing()) dialog.getDialogPane().getScene().getWindow().requestFocus();
            });
        };
        dialog.initModality(Modality.NONE);
        owner.addEventFilter(InputEvent.ANY, block);
        owner.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, block);
        owner.focusedProperty().addListener(passFocusOn);
        try {
            return dialog.showAndWait();
        } finally {
            owner.removeEventFilter(InputEvent.ANY, block);
            owner.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, block);
            owner.focusedProperty().removeListener(passFocusOn);
        }
    }
}
