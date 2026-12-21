package agh.po.symulatorgui;

import agh.po.symulator.RodzajSilnika;
import agh.po.symulator.Samochód;
import agh.po.symulator.Silnik;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

public class DodajSamochodController {

    private SamochodController mainController;

    @FXML private TextField modelTextField;
    @FXML private TextField registrationTextField;
    @FXML private TextField weightTextField;
    @FXML private ComboBox<RodzajSilnika> engineComboBox;

    @FXML private Button confirmButton;
    @FXML private Button cancelButton;

    public void setMainController(SamochodController mainController) {
        this.mainController = mainController;
    }

    @FXML
    public void initialize() {
        engineComboBox.getItems().addAll(RodzajSilnika.values());
        engineComboBox.getSelectionModel().selectFirst();
    }

    @FXML
    private void onConfirmButton() {
        String model = modelTextField.getText().trim();
        String numerRejestracyjny =
                registrationTextField.getText().trim();

        if (model.isEmpty() || numerRejestracyjny.isEmpty()) {
            pokazBlad("Uzupełnij model i numer rejestracyjny.");
            return;
        }

        if (mainController.czyIstniejeRejestracja(numerRejestracyjny)) {
            pokazBlad("Samochód o takim numerze rejestracyjnym już istnieje.");
            return;
        }

        double waga;

        try {
            waga = Double.parseDouble(weightTextField.getText().trim());
        } catch (NumberFormatException e) {
            pokazBlad("Waga musi być liczbą.");
            return;
        }

        if (!Double.isFinite(waga) || waga <= 0) {
            pokazBlad("Waga musi być większa od zera.");
            return;
        }

        if (engineComboBox.getValue() == null) {
            pokazBlad("Wybierz silnik.");
            return;
        }

        Silnik silnik = engineComboBox.getValue().utworz();

        Samochód nowy = new Samochód(
                model,
                numerRejestracyjny,
                waga,
                silnik
        );

        mainController.dodajSamochod(nowy);

        Stage stage = (Stage) confirmButton.getScene().getWindow();
        stage.close();
    }

    @FXML
    private void onCancelButton() {
        Stage stage = (Stage) cancelButton.getScene().getWindow();
        stage.close();
    }

    private void pokazBlad(String wiadomosc) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Błąd");
        alert.setHeaderText(null);
        alert.setContentText(wiadomosc);
        alert.showAndWait();
    }
}