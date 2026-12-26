package com.gaskony.python3;

import java.math.BigInteger;

/**
 * A JSON number from the Python bridge as a Java number of the same kind, in every scope (the gateway's reader and
 * the Designer and Vision {@code system.python3.*}). Python's json writes an int with no point or exponent and a
 * float always with one (or as NaN/Infinity), so a number with only digits is an int: Integer when it fits, else
 * Long, else BigInteger; anything else is a Double.
 */
public final class PythonNumbers {

    private PythonNumbers() {
    }

    public static Number toJavaNumber(String s) {
        if (s.matches("-?\\d+")) {
            BigInteger big = new BigInteger(s);
            if (big.bitLength() < 32) {
                return big.intValue();
            }
            return big.bitLength() < 64 ? (Number) big.longValue() : big;
        }
        return Double.parseDouble(s);
    }
}
