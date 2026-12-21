package agh.po.symulator;

public class SkrzyniaBiegów extends Komponent {
    private int aktualnyBieg = 0;
    private int ilośćBiegów = 6;

    private Sprzęgło sprzęgło = new Sprzęgło();

    private double[] przełożenia = {0, 1, 2, 3, 4, 5, 6};

    public int getAktualnyBieg() {
        return aktualnyBieg;
    }

    public int getIlośćBiegów() {
        return ilośćBiegów;
    }

    public void zwiększBieg() {
        if (!sprzęgło.isStanSprzęgła()) {
            throw new IllegalStateException("Sprzęgło nie jest wciśnięte");
        }

        if (aktualnyBieg < ilośćBiegów) {
            aktualnyBieg++;
        }
    }

    public void zmniejszBieg() {
        if (!sprzęgło.isStanSprzęgła()) {
            throw new IllegalStateException("Sprzęgło nie jest wciśnięte");
        }

        if (aktualnyBieg > 0) {
            aktualnyBieg--;
        }
    }

    public Sprzęgło getSprzęgło() {
        return sprzęgło;
    }

    public SkrzyniaBiegów() {
        super("BMW Manual 6-biegowa", 12000, 65);
    }

    public SkrzyniaBiegów(int ilośćBiegów, Sprzęgło sprzęgło) {
        super("BMW Manual " + ilośćBiegów + "-biegowa", 12000, 65);

        if (ilośćBiegów < 1 || ilośćBiegów >= przełożenia.length) {
            throw new IllegalArgumentException(
                    "Brak przełożeń dla podanej liczby biegów"
            );
        }

        this.ilośćBiegów = ilośćBiegów;
        this.sprzęgło = sprzęgło;
    }

    public double getAktPrzełożenie() {
        return przełożenia[aktualnyBieg];
    }
}