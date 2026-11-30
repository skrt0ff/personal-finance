package ru.skillfactory.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class Money {
    static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MAX = new BigDecimal("999999999999.99");

    private Money() {}

    static BigDecimal parse(String raw, boolean allowZero) {
        String text = raw.strip().replace(',', '.');
        if (!text.matches("[0-9]{1,12}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("Укажите сумму с точностью до двух знаков, например 125.50.");
        }
        return checked(new BigDecimal(text), allowZero);
    }

    static BigDecimal checked(BigDecimal value, boolean allowZero) {
        if (value.signum() < 0 || (!allowZero && value.signum() == 0)
                || value.compareTo(MAX) > 0 || value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Сумма вне допустимого диапазона.");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
}
