module dev.rsems.plexportsettingsmanager {
	requires javafx.controls;
	requires javafx.fxml;
	requires java.xml;

	opens dev.rsems.plexportsettingsmanager to javafx.fxml;
	exports dev.rsems.plexportsettingsmanager;
}