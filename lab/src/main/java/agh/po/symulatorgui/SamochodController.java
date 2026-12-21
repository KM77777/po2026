package agh.po.symulatorgui;

import agh.po.symulator.Komponent;
import agh.po.symulator.Samochód;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.AnchorPane;

public class SamochodController {

    private Samochód samochod;

    private ObservableList<Samochód> samochody =
            FXCollections.observableArrayList();

    @FXML private ComboBox<Samochód> carComboBox;

    @FXML private TextField modelTextField;
    @FXML private TextField registrationTextField;
    @FXML private TextField weightTextField;
    @FXML private TextField speedTextField;
    @FXML private TextField statusTextField;

    @FXML private TextField engineNameTextField;
    @FXML private TextField enginePriceTextField;
    @FXML private TextField engineWeightTextField;
    @FXML private TextField rpmTextField;

    @FXML private TextField gearboxNameTextField;
    @FXML private TextField gearboxPriceTextField;
    @FXML private TextField gearboxWeightTextField;
    @FXML private TextField gearTextField;

    @FXML private TextField clutchNameTextField;
    @FXML private TextField clutchPriceTextField;
    @FXML private TextField clutchWeightTextField;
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
    public void initialize() {
        samochody.add(new Samochód("BMW M3", "KR 12345", 1750));
        samochody.add(new Samochód("BMW M5", "KR 67890", 1970));
        samochody.add(new Samochód("BMW M8", "KR 54321", 1900));

        carComboBox.setItems(samochody);
        carComboBox.getSelectionModel().selectFirst();

        samochod = carComboBox.getSelectionModel().getSelectedItem();

        refresh();

        carComboBox.setOnAction(event -> {
            samochod = carComboBox.getSelectionModel().getSelectedItem();
            refresh();
        });
    }

    @FXML
    private void onStartButton() {
        samochod.włącz();
        refresh();
    }

    @FXML
    private void onStopButton() {
        samochod.wyłącz();
        refresh();
    }

    @FXML
    private void onAccelerateButton() {
        if (samochod.getSilnik().getObroty() > 0) {
            samochod.getSilnik().zwiększObroty(500);
            refresh();
        }
    }

    @FXML
    private void onDecelerateButton() {
        if (samochod.getSilnik().getObroty() > 0) {
            samochod.getSilnik().zmniejszObroty(500);
            refresh();
        }
    }

    @FXML
    private void onGearUpButton() {
        try {
            samochod.getSkrzynia().zwiększBieg();
        } catch (IllegalStateException e) {
            pokazBlad(e.getMessage());
        }
        refresh();
    }

    @FXML
    private void onGearDownButton() {
        try {
            samochod.getSkrzynia().zmniejszBieg();
        } catch (IllegalStateException e) {
            pokazBlad(e.getMessage());
        }
        refresh();
    }

    private void pokazBlad(String wiadomosc) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Błąd zmiany biegu");
        alert.setHeaderText(null);
        alert.setContentText(wiadomosc);
        alert.showAndWait();
    }

    @FXML
    private void onPressClutchButton() {
        samochod.getSkrzynia().getSprzęgło().wciśnij();
        refresh();
    }

    @FXML
    private void onReleaseClutchButton() {
        samochod.getSkrzynia().getSprzęgło().zwolnij();
        refresh();
    }

    private void wyswietlKomponent(Komponent komponent,
                                   TextField nazwa,
                                   TextField cena,
                                   TextField waga) {

        nazwa.setText(komponent.getNazwa());
        cena.setText(String.valueOf(komponent.getCena()));
        waga.setText(String.valueOf(komponent.getWaga()));
    }

    private void refresh() {
        modelTextField.setText(samochod.getModel());
        registrationTextField.setText(samochod.getNumerRejestracyjny());
        weightTextField.setText(String.valueOf(samochod.getWaga()));

        wyswietlKomponent(
                samochod.getSilnik(),
                engineNameTextField,
                enginePriceTextField,
                engineWeightTextField
        );

        wyswietlKomponent(
                samochod.getSkrzynia(),
                gearboxNameTextField,
                gearboxPriceTextField,
                gearboxWeightTextField
        );

        wyswietlKomponent(
                samochod.getSkrzynia().getSprzęgło(),
                clutchNameTextField,
                clutchPriceTextField,
                clutchWeightTextField
        );

        rpmTextField.setText(String.valueOf(samochod.getSilnik().getObroty()));
        gearTextField.setText(String.valueOf(samochod.getSkrzynia().getAktualnyBieg()));
        speedTextField.setText(String.valueOf(samochod.getAktPrędkość()));

        if (samochod.getSilnik().getObroty() > 0) {
            statusTextField.setText("Włączony");
        } else {
            statusTextField.setText("Wyłączony");
        }

        if (samochod.getSkrzynia().getSprzęgło().isStanSprzęgła()) {
            clutchTextField.setText("Wciśnięte");
        } else {
            clutchTextField.setText("Zwolnione");
        }

        carImageView.setTranslateX(samochod.getPozycja().getX());
        carImageView.setTranslateY(samochod.getPozycja().getY());
    }
}