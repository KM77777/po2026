package agh.po.symulatorgui;

import agh.po.symulator.Samochód;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.AnchorPane;

public class SamochodController {

    @FXML private ComboBox<Samochód> carComboBox;

    @FXML private TextField modelTextField;
    @FXML private TextField registrationTextField;
    @FXML private TextField weightTextField;
    @FXML private TextField speedTextField;
    @FXML private TextField statusTextField;

    @FXML private TextField rpmTextField;
    @FXML private TextField gearTextField;
    @FXML private TextField clutchTextField;

    @FXML private Button startButton;
    @FXML private Button stopButton;
    @FXML private Button accelerateButton;
    @FXML private Button decelerateButton;
    @FXML private Button gearUpButton;
    @FXML private Button gearDownButton;
    @FXML private Button pressClutchButton;
    @FXML private Button releaseClutchButton;

    @FXML private AnchorPane mapPane;
    @FXML private ImageView carImageView;

    @FXML
    private void onStartButton() {
        System.out.println("Włącz samochód");
    }

    @FXML
    private void onStopButton() {
        System.out.println("Wyłącz samochód");
    }

    @FXML
    private void onAccelerateButton() {
        System.out.println("Dodaj gazu");
    }

    @FXML
    private void onDecelerateButton() {
        System.out.println("Ujmij gazu");
    }

    @FXML
    private void onGearUpButton() {
        System.out.println("Zwiększ bieg");
    }

    @FXML
    private void onGearDownButton() {
        System.out.println("Zmniejsz bieg");
    }

    @FXML
    private void onPressClutchButton() {
        System.out.println("Wciśnij sprzęgło");
    }

    @FXML
    private void onReleaseClutchButton() {
        System.out.println("Zwolnij sprzęgło");
    }

}