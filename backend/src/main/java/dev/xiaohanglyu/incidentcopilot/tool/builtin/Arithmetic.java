package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Recursive descent over the length-limited expression. Only parentheses recurse.
 */
final class Arithmetic {
    private static final int MAX_DEPTH = 32;
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private final String expression;
    private int position;

    Arithmetic(String expression) {
        this.expression = expression;
    }

    BigDecimal evaluate() {
        int depth = 0;
        for (char token : expression.toCharArray()) {
            if (token == '(') {
                depth++;
            } else if (token == ')') {
                depth--;
            }

            if (depth > MAX_DEPTH || depth < 0) {
                throw new IllegalArgumentException();
            }
        }

        if (depth != 0) {
            throw new IllegalArgumentException();
        }

        BigDecimal value = sum();

        if (position != expression.length()) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    private BigDecimal sum() {
        BigDecimal value = product();
        while (true) {
            if (consume('+')) {
                value = value.add(product());
            } else if (consume('-')) {
                value = value.subtract(product());
            } else {
                return value;
            }
        }
    }

    private BigDecimal product() {
        BigDecimal value = factor();
        while (true) {
            if (consume('*')) {
                value = value.multiply(factor());
            } else if (consume('/')) {
                value = value.divide(factor(), PRECISION);
            } else {
                return value;
            }
        }
    }

    private BigDecimal factor() {
        boolean negative = consume('-');

        if (!negative) {
            consume('+');
        }
        BigDecimal value;

        if (consume('(')) {
            value = sum();

            if (!consume(')')) {
                throw new IllegalArgumentException();
            }
        } else {
            int start = position;
            while (position < expression.length()) {
                char token = expression.charAt(position);

                if (token != '.' && !Character.isDigit(token)) {
                    break;
                }
                position++;
            }
            value = new BigDecimal(expression.substring(start, position));
        }
        return negative ? value.negate() : value;
    }

    private boolean consume(char token) {
        while (position < expression.length() && expression.charAt(position) == ' ') {
            position++;
        }

        if (position == expression.length() || expression.charAt(position) != token) {
            return false;
        }
        position++;
        return true;
    }
}
