package com.challazo.auth.admin;

import java.util.Locale;

import com.challazo.auth.user.User;

/** The Student Management search box: name, email, IDs, user id, or mobile digits. */
final class UserQuery {

    private UserQuery() {
    }

    static boolean matches(User user, String needle) {
        String[] fields = {user.getName(), user.getEmail(), user.getNiatId(), user.getCollegeId(),
                user.getEmployeeId(), user.getId().toString(), user.getMobileNo()};
        for (String field : fields) {
            if (field != null && field.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        // "+91 96401 98259" arrives as digits; a few digits must still hit +919640198259.
        String queryDigits = phoneDigits(needle);
        if (queryDigits.isEmpty()) {
            return false;
        }
        String stored = phoneDigits(user.getMobileNo() == null ? "" : user.getMobileNo());
        return !stored.isEmpty() && stored.contains(queryDigits);
    }

    /** Digits of a phone-like string; empty when it contains letters. */
    static String phoneDigits(String value) {
        StringBuilder digits = new StringBuilder();
        for (char c : value.toCharArray()) {
            if (Character.isDigit(c)) {
                digits.append(c);
            } else if (Character.isLetter(c)) {
                return "";
            }
        }
        return digits.toString();
    }
}
