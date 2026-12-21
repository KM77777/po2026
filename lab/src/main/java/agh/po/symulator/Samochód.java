package agh.po.symulator;

import java.util.ArrayList;
import java.util.List;

public class Samochód extends Thread {
    private final Silnik silnik;
    private final SkrzyniaBiegów skrzynia;
    private final Pozycja pozycja;

    private volatile Pozycja cel;

    private String model;
    private String numerRejestracyjny;
    private double waga;

    private final List<SamochodListener> listeners =
            new ArrayList<>();

    public void addListener(SamochodListener l) {
        listeners.add(l);
    }

    public void removeListener(SamochodListener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        for (SamochodListener l : listeners) {
            l.update();
        }
    }

    public Samochód(Silnik silnik, SkrzyniaBiegów skrzynia, Pozycja pozycja) {
        this.silnik = silnik;
        this.skrzynia = skrzynia;
        this.pozycja = pozycja;

        setDaemon(true);
        start();
    }

    public Samochód() {
        this(new Silnik(), new SkrzyniaBiegów(), new Pozycja());
    }

    public Samochód(String model, String numerRejestracyjny, double waga) {
        this();
        this.model = model;
        this.numerRejestracyjny = numerRejestracyjny;
        this.waga = waga;
    }

    public Samochód(String model, String numerRejestracyjny,
                    double waga, Silnik silnik) {
        this(silnik, new SkrzyniaBiegów(), new Pozycja());
        this.model = model;
        this.numerRejestracyjny = numerRejestracyjny;
        this.waga = waga;
    }

    public String getModel() {
        return model;
    }

    public String getNumerRejestracyjny() {
        return numerRejestracyjny;
    }

    public double getWaga() {
        return waga;
    }

    @Override
    public String toString() {
        return model + " - " + numerRejestracyjny;
    }

    public void włącz() {
        silnik.uruchom();
        notifyListeners();
    }

    public void wyłącz() {
        silnik.zatrzymaj();

        Sprzęgło sprzęgło = skrzynia.getSprzęgło();
        sprzęgło.wciśnij();

        while (skrzynia.getAktualnyBieg() > 0) {
            skrzynia.zmniejszBieg();
        }

        sprzęgło.zwolnij();
        notifyListeners();
    }

    public void zwiększBieg() {
        skrzynia.zwiększBieg();
        notifyListeners();
    }

    public void zmniejszBieg() {
        skrzynia.zmniejszBieg();
        notifyListeners();
    }

    public void dodajGazu() {
        if (silnik.getObroty() > 0) {
            silnik.zwiększObroty(500);
            notifyListeners();
        }
    }

    public void ujmijGazu() {
        if (silnik.getObroty() > 0) {
            silnik.zmniejszObroty(500);
            notifyListeners();
        }
    }

    public void wciśnijSprzęgło() {
        skrzynia.getSprzęgło().wciśnij();
        notifyListeners();
    }

    public void zwolnijSprzęgło() {
        skrzynia.getSprzęgło().zwolnij();
        notifyListeners();
    }

    public double getAktPrędkość() {
        if (skrzynia.getSprzęgło().isStanSprzęgła()) {
            return 0;
        }

        return 0.001 * silnik.getObroty()
                * skrzynia.getAktPrzełożenie();
    }

    public void jedźDo(Pozycja nowyCel) {
        this.cel = nowyCel;
    }

    @Override
    public void run() {
        double dt = 0.1;

        while (true) {
            Pozycja docelowa = cel;

            if (docelowa != null && !pozycja.rowna(docelowa)) {
                pozycja.przemiesc(dt, getAktPrędkość(), docelowa);
                notifyListeners();
            }

            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void wypiszStan() {
        System.out.printf(
                "Obroty: %d | Bieg: %d | Sprzęgło wciśnięte: %b | Pozycja: %s%n",
                silnik.getObroty(),
                skrzynia.getAktualnyBieg(),
                skrzynia.getSprzęgło().isStanSprzęgła(),
                pozycja.getPozycja()
        );
    }

    public Silnik getSilnik() {
        return silnik;
    }

    public SkrzyniaBiegów getSkrzynia() {
        return skrzynia;
    }

    public Pozycja getPozycja() {
        return pozycja;
    }

    public static void main(String[] args) throws InterruptedException {
        Samochód auto = new Samochód("BMW M3", "KR 12345", 1750);

        auto.włącz();
        auto.wciśnijSprzęgło();
        auto.zwiększBieg();
        auto.zwiększBieg();
        auto.zwolnijSprzęgło();

        auto.dodajGazu();
        auto.dodajGazu();

        auto.jedźDo(new Pozycja(30, 40));

        for (int i = 0; i < 20; i++) {
            System.out.println(auto.getPozycja().getPozycja());
            Thread.sleep(100);
        }

        auto.wyłącz();
    }
}