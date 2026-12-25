package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.Locale;

/**
 * .calc &lt;expression&gt;: a calculator. + - * / ^ % (remainder), brackets, 15k / 1.2m / 3b / 2t, commas and ¢ are
 * ignored (1,500¢), "x" also multiplies, "ans" is the last answer, sqrt() abs() round() floor() ceil() min() max()
 * log() ln(), pi and e. Starting with an operator continues from the last answer (.calc * 4).
 */
public class CalcCommand extends Command {
    private static double ans;

    public CalcCommand() {
        super("calc", "Calculator: .calc 15k * 4 + 1,200 / .calc (3+4)^2 / .calc sqrt(81) / .calc * 2 (continues from the last answer). k m b t, ans, pi, e.", "calculate", "math");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            info("Last answer: %s. Use .calc <expression>, e.g. .calc 15k * 4 + 1,200", fmt(ans));
            return SINGLE_SUCCESS;
        });
        builder.then(argument("expression", StringArgumentType.greedyString()).executes(ctx -> {
            String in = StringArgumentType.getString(ctx, "expression").trim();
            String expr = in.matches("^[*/^%+].*") ? "ans" + in : in;
            try {
                double v = new Parser(expr).parse();
                if (Double.isNaN(v) || Double.isInfinite(v)) { error("%s = not a number (divided by zero?)", in); return SINGLE_SUCCESS; }
                ans = v;
                info("%s = %s", expr, fmt(v) + (Math.abs(v) >= 10_000 ? " (" + com.sacdj.reachthrough.modules.ItemInfo.shortMoney(v) + ")" : ""));
            } catch (IllegalArgumentException e) {
                error("Can't work that out: %s", e.getMessage());
            }
            return SINGLE_SUCCESS;
        }));
    }

    private static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.format(Locale.ROOT, "%,d", (long) v);
        String s = String.format(Locale.ROOT, "%,.6f", v).replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    /** Recursive-descent parser: sum -> product -> power -> unary -> atom. */
    private static final class Parser {
        private final String s;
        private int i;

        Parser(String text) {
            s = text.toLowerCase(Locale.ROOT).replace(",", "").replace("¢", "").replace("×", "*").replace("÷", "/");
        }

        double parse() {
            double v = sum();
            skip();
            if (i < s.length()) throw new IllegalArgumentException("unexpected \"" + s.substring(i) + "\"");
            return v;
        }

        private void skip() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private boolean eat(char c) {
            skip();
            if (i < s.length() && s.charAt(i) == c) { i++; return true; }
            return false;
        }

        private double sum() {
            double v = product();
            while (true) {
                if (eat('+')) v += product();
                else if (eat('-')) v -= product();
                else return v;
            }
        }

        private double product() {
            double v = power();
            while (true) {
                if (eat('*')) v *= power();
                else if (eat('/')) v /= power();
                else if (eat('%')) v %= power();
                else if (timesX()) v *= power();
                else return v;
            }
        }

        /** "x" between numbers multiplies (4x5), but not the start of a word. */
        private boolean timesX() {
            skip();
            if (i < s.length() && s.charAt(i) == 'x' && (i + 1 >= s.length() || !Character.isLetter(s.charAt(i + 1)))) { i++; return true; }
            return false;
        }

        private double power() {
            double b = unary();
            if (eat('^')) return Math.pow(b, power()); // right-associative
            return b;
        }

        private double unary() {
            if (eat('-')) return -unary();
            if (eat('+')) return unary();
            return atom();
        }

        private double atom() {
            skip();
            if (eat('(')) {
                double v = sum();
                if (!eat(')')) throw new IllegalArgumentException("missing )");
                return suffix(v);
            }
            int start = i;
            if (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                if (i < s.length() && s.charAt(i) == 'e' && i + 1 < s.length() && (Character.isDigit(s.charAt(i + 1)) || s.charAt(i + 1) == '-')) {
                    i += 2;
                    while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
                }
                double v;
                try { v = Double.parseDouble(s.substring(start, i)); } catch (NumberFormatException e) { throw new IllegalArgumentException("bad number " + s.substring(start, i)); }
                return suffix(v);
            }
            while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
            String w = s.substring(start, i);
            if (w.isEmpty()) throw new IllegalArgumentException(i < s.length() ? "unexpected \"" + s.charAt(i) + "\"" : "it ends too soon");
            switch (w) {
                case "ans": return suffix(ans);
                case "pi": return Math.PI;
                case "e": return Math.E;
            }
            if (!eat('(')) throw new IllegalArgumentException("unknown word \"" + w + "\"");
            double a = sum(), b = Double.NaN;
            if (eat(';') || eat(',')) b = sum();
            if (!eat(')')) throw new IllegalArgumentException("missing ) after " + w);
            return switch (w) {
                case "sqrt" -> Math.sqrt(a);
                case "abs" -> Math.abs(a);
                case "round" -> Math.round(a);
                case "floor" -> Math.floor(a);
                case "ceil" -> Math.ceil(a);
                case "log" -> Math.log10(a);
                case "ln" -> Math.log(a);
                case "min" -> Double.isNaN(b) ? a : Math.min(a, b);
                case "max" -> Double.isNaN(b) ? a : Math.max(a, b);
                default -> throw new IllegalArgumentException("unknown function " + w + "()");
            };
        }

        /** 15k, 1.2m, 3b, 2t. */
        private double suffix(double v) {
            if (i < s.length()) {
                char c = s.charAt(i);
                boolean word = i + 1 < s.length() && Character.isLetter(s.charAt(i + 1));
                if (!word) {
                    switch (c) {
                        case 'k': i++; return v * 1e3;
                        case 'm': i++; return v * 1e6;
                        case 'b': i++; return v * 1e9;
                        case 't': i++; return v * 1e12;
                    }
                }
            }
            return v;
        }
    }
}
