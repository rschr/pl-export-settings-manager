package dev.rsems.plexportsettingsmanager;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.ResourceBundle;

public class PhotoLabApp extends Application {

    private MainController controller;

    public static final String VERSION = "0.6.1";

    @Override
    public void start(Stage stage) throws IOException {
        ResourceBundle bundle = ResourceBundle.getBundle(
                "dev.rsems.plexportsettingsmanager.messages",
                Locale.getDefault());
        FXMLLoader loader = new FXMLLoader(
                PhotoLabApp.class.getResource("main-view.fxml"), bundle);
        Scene scene = new Scene(loader.load());
        controller = loader.getController();
        stage.setTitle("PL Export Settings Manager " + VERSION);
        stage.setScene(scene);
        stage.setOnCloseRequest(controller::handleCloseRequest);
        for (int size : new int[] {16, 32, 48, 64, 128, 256}) {
            URL url = PhotoLabApp.class.getResource("icon-" + size + ".png");
            if (url != null) stage.getIcons().add(new Image(url.toExternalForm()));
        }
        stage.show();
        controller.startBackups(new AppSettings(AppSettings.defaultFile()));
    }

    @Override
    public void stop() {
        controller.stopBackups();
    }
}
