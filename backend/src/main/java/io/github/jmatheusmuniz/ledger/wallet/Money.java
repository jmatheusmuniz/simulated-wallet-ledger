package io.github.jmatheusmuniz.ledger.wallet;

import java.util.Objects;

/**
 * Non-negative monetary amount stored as exact integer cents.
 * Avoids floating-point rounding errors (such as 0.1 + 0.2 != 0.3).
 */
public record Money(long cents) implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    public Money {
        if (cents < 0) {
            throw new IllegalArgumentException("Money amount cannot be negative: " + cents);
        }
    }

    public static Money ofCents(long cents) {
        return cents == 0 ? ZERO : new Money(cents);
    }

    public static Money ofReais(long reais, int cents) {
        if (reais < 0) {
            throw new IllegalArgumentException("Reais cannot be negative: " + reais);
        }
        if (cents < 0 || cents > 99) {
            throw new IllegalArgumentException("Cents must be between 0 and 99: " + cents);
        }
        long totalCents = Math.addExact(Math.multiplyExact(reais, 100L), cents);
        return ofCents(totalCents);
    }

    public Money plus(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        return ofCents(Math.addExact(this.cents, other.cents));
    }

    public Money minus(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        if (this.cents < other.cents) {
            throw new IllegalArgumentException(
                    "Insufficient funds: cannot subtract " + other + " from " + this);
        }
        return ofCents(this.cents - other.cents);
    }

    public boolean isZero() {
        return cents == 0;
    }

    public boolean isPositive() {
        return cents > 0;
    }

    public boolean isGreaterThanOrEqual(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        return this.cents >= other.cents;
    }

    @Override
    public int compareTo(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        return Long.compare(this.cents, other.cents);
    }

    public String formatBrl() {
        long reais = cents / 100;
        long remainder = cents % 100;
        String digits = Long.toString(reais);
        StringBuilder grouped = new StringBuilder(digits.length() + digits.length() / 3);
        int firstGroup = digits.length() % 3;
        if (firstGroup == 0) {
            firstGroup = 3;
        }
        grouped.append(digits, 0, firstGroup);
        for (int i = firstGroup; i < digits.length(); i += 3) {
            grouped.append('.').append(digits, i, i + 3);
        }
        return "R$ " + grouped + "," + (remainder < 10 ? "0" : "") + remainder;
    }
}
