package com.stockflow.supplier.internal;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

// público e com construtor público porque o Hibernate Validator instancia por reflexão
public class ValidCnpjValidator implements ConstraintValidator<ValidCnpj, String> {

    private static final int LENGTH = 14;
    private static final int[] FIRST_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] SECOND_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        var digits = value.replaceAll("[.\\-/\\s]", "");
        if (!digits.matches("[0-9]{" + LENGTH + "}") || allDigitsEqual(digits)) {
            return false;
        }
        return verifier(digits, FIRST_WEIGHTS) == digit(digits, 12)
                && verifier(digits, SECOND_WEIGHTS) == digit(digits, 13);
    }

    private static int verifier(String digits, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += digit(digits, i) * weights[i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    private static int digit(String digits, int index) {
        return digits.charAt(index) - '0';
    }

    private static boolean allDigitsEqual(String digits) {
        return digits.chars().allMatch(c -> c == digits.charAt(0));
    }
}
