package agh.po.symulatorgui;

import agh.po.symulator.Komponent;
import agh.po.symulator.Pozycja;
import agh.po.symulator.Samochód;
import agh.po.symulator.SamochodListener;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.AnchorPane;
import javafx.stage.Stage;

import java.io.IOException;

public class SamochodController implements SamochodListener {

    private Samochód samochod;

    private ObservableList<Samochód> samochody =
            FXCollections.observableArrayList();

    @FXML private ComboBox<Samochód> carComboBox;
    @FXML private Button addCarButton;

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

        carComboBox.setOnAction(event ->
                ustawAktywny(carComboBox.getSelectionModel().getSelectedItem()));

        carComboBox.getSelectionModel().selectFirst();
        ustawAktywny(carComboBox.getSelectionModel().getSelectedItem());

        mapPane.setOnMouseClicked(event -> {
            Pozycja cel = new Pozycja(event.getX(), event.getY());
            samochod.jedźDo(cel);
        });
    }

    private void ustawAktywny(Samochód nowy) {
        if (nowy == null || samochod == nowy) {
            return;
        }

        if (samochod != null) {
            samochod.removeListener(this);
        }

        samochod = nowy;
        samochod.addListener(this);

        refresh();
    }

    @FXML
    private void onAddCarButton() throws IOException {
        FXMLLoader loader = new FXMLLoader(
                getClass().getResource("dodaj-samochod-view.fxml")
        );

        Stage stage = new Stage();
        stage.setScene(new Scene(loader.load()));
        stage.setTitle("Dodaj nowy samochód");

        DodajSamochodController controller = loader.getController();
        controller.setMainController(this);

        stage.show();
    }

    public void dodajSamochod(Samochód nowy) {
        samochody.add(nowy);
        carComboBox.getSelectionModel().select(nowy);
        ustawAktywny(nowy);
    }

    public boolean czyIstniejeRejestracja(String numerRejestracyjny) {
        for (Samochód auto : samochody) {
            if (auto.getNumerRejestracyjny()
                    .equalsIgnoreCase(numerRejestracyjny)) {
                return true;
            }
        }

        return false;
    }

    @Override
    public void update() {
        Platform.runLater(() -> refresh());
    }

    @FXML
    private void onStartButton() {
        samochod.włącz();
    }

    @FXML
    private void onStopButton() {
        samochod.wyłącz();
    }

    @FXML
    private void onAccelerateButton() {
        samochod.dodajGazu();
    }

    @FXML
    private void onDecelerateButton() {
        samochod.ujmijGazu();
    }

    @FXML
    private void onGearUpButton() {
        try {
            samochod.zwiększBieg();
        } catch (IllegalStateException e) {
            pokazBlad(e.getMessage());
        }
    }

    @FXML
    private void onGearDownButton() {
        try {
            samochod.zmniejszBieg();
        } catch (IllegalStateException e) {
            pokazBlad(e.getMessage());
        }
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
        samochod.wciśnijSprzęgło();
    }

    @FXML
    private void onReleaseClutchButton() {
        samochod.zwolnijSprzęgło();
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