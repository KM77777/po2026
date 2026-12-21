package agh.po.symulator;

public class Sprzęgło extends Komponent {
    private boolean stanSprzęgła = false;

    public Sprzęgło() {
        super("BMW Sprzęgło sportowe", 3500, 12);
    }

    public void wciśnij() {
        stanSprzęgła = true;
    }

    public void zwolnij() {
        stanSprzęgła = false;
    }

    public boolean isStanSprzęgła() {
        return stanSprzęgła;
    }
}