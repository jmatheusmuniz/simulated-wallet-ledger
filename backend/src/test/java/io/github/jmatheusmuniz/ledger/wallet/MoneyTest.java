package io.github.jmatheusmuniz.ledger.wallet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyTest {

    @Test
    void createsValidAmounts() {
        assertEquals(0L, Money.ZERO.cents());
        assertSame(Money.ZERO, Money.ofCents(0));
        assertEquals(5000L, Money.ofCents(5000).cents());
        assertEquals(100000L, Money.ofReais(1000, 0).cents());
        assertEquals(1205L, Money.ofReais(12, 5).cents());
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, -100, Long.MIN_VALUE})
    void rejectsNegativeCents(long invalidCents) {
        assertThrows(IllegalArgumentException.class, () -> new Money(invalidCents));
        assertThrows(IllegalArgumentException.class, () -> Money.ofCents(invalidCents));
    }

    @ParameterizedTest
    @CsvSource({
            "-1, 0",
            "1, -1",
            "1, 100"
    })
    void rejectsInvalidReaisAndCents(long reais, int cents) {
        assertThrows(IllegalArgumentException.class, () -> Money.ofReais(reais, cents));
    }

    @Test
    void rejectsArithmeticOverflow() {
        assertThrows(ArithmeticException.class, () -> Money.ofReais(Long.MAX_VALUE, 0));
        assertThrows(ArithmeticException.class,
                () -> Money.ofCents(Long.MAX_VALUE).plus(Money.ofCents(1)));
    }

    @Test
    void addsAmountsExactlyInCents() {
        Money sum = Money.ofCents(10).plus(Money.ofCents(20));
        assertEquals(Money.ofCents(30), sum);
    }

    @Test
    void subtractsValidAmounts() {
        assertEquals(Money.ofCents(60), Money.ofCents(100).minus(Money.ofCents(40)));
        assertSame(Money.ZERO, Money.ofCents(50).minus(Money.ofCents(50)));
    }

    @Test
    void rejectsSubtractionResultingInNegativeBalance() {
        assertThrows(IllegalArgumentException.class,
                () -> Money.ofCents(40).minus(Money.ofCents(50)));
    }

    @Test
    void rejectsNullArguments() {
        Money amount = Money.ofCents(100);
        assertThrows(NullPointerException.class, () -> amount.plus(null));
        assertThrows(NullPointerException.class, () -> amount.minus(null));
        assertThrows(NullPointerException.class, () -> amount.isGreaterThanOrEqual(null));
        assertThrows(NullPointerException.class, () -> amount.compareTo(null));
    }

    @Test
    void supportsEqualityComparisonAndPredicates() {
        Money fifty = Money.ofCents(5000);
        Money anotherFifty = Money.ofReais(50, 0);
        Money hundred = Money.ofReais(100, 0);

        assertEquals(fifty, anotherFifty);
        assertNotEquals(fifty, hundred);

        assertTrue(Money.ZERO.isZero());
        assertFalse(Money.ZERO.isPositive());
        assertFalse(fifty.isZero());
        assertTrue(fifty.isPositive());

        assertTrue(fifty.isGreaterThanOrEqual(anotherFifty));
        assertTrue(hundred.isGreaterThanOrEqual(fifty));
        assertFalse(fifty.isGreaterThanOrEqual(hundred));

        assertTrue(fifty.compareTo(hundred) < 0);
        assertEquals(0, fifty.compareTo(anotherFifty));
        assertTrue(hundred.compareTo(fifty) > 0);
    }

    @ParameterizedTest
    @CsvSource({
            "0, 'R$ 0,00'",
            "5, 'R$ 0,05'",
            "50, 'R$ 0,50'",
            "100, 'R$ 1,00'",
            "5000, 'R$ 50,00'",
            "100000, 'R$ 1.000,00'",
            "123456789, 'R$ 1.234.567,89'"
    })
    void formatsBrlDeterministically(long cents, String expected) {
        assertEquals(expected, Money.ofCents(cents).formatBrl());
    }
}
