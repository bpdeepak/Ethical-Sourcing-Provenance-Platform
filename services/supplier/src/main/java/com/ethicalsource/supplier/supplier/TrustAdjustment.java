package com.ethicalsource.supplier.supplier;

/** Outcome of a trust adjustment after clamping to 0..100. */
public record TrustAdjustment(int previousScore, int newScore) {

    public boolean changed() {
        return previousScore != newScore;
    }

    public int delta() {
        return newScore - previousScore;
    }
}
