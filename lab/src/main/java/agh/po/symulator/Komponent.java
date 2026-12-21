package agh.po.symulator;

public class Komponent {
    private String producent;
    private String model;
    private String nazwa;
    private double cena;
    private double waga;

    public Komponent() {

    }

    public Komponent(String producent, String model) {
        this.producent = producent;
        this.model = model;
    }

    public Komponent(String nazwa, double cena, double waga) {
        this.nazwa = nazwa;
        this.cena = cena;
        this.waga = waga;
    }

    public String getProducent() {
        return producent;
    }

    public String getModel() {
        return model;
    }

    public String getNazwa() {
        return nazwa;
    }

    public double getCena() {
        return cena;
    }

    public double getWaga() {
        return waga;
    }
}