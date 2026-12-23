package com.quest.voiceover.utility;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LevenshteinUtilityTest {

    private static final double EXACT = 0.0;
    private static final String ALPHABET = "abcde é’.";

    @Test
    public void matchingLengthsNeverRuleOutAMatch() {
        for (int sourceLength = 1; sourceLength <= 200; sourceLength++) {
            String source = "a".repeat(sourceLength);
            for (int targetLength = 1; targetLength <= 300; targetLength++) {
                double bestPossibleSimilarity = (double) Math.min(sourceLength, targetLength) / Math.max(sourceLength, targetLength);
                if (!LevenshteinUtility.isMatch(bestPossibleSimilarity)) {
                    continue;
                }
                assertTrue(targetLength >= LevenshteinUtility.shortestMatchingLength(source));
                assertTrue(targetLength <= LevenshteinUtility.longestMatchingLength(source));
            }
        }
    }

    @Test
    public void similarityIfMatchAgreesWithTheFullDistance() {
        Random random = new Random(1);
        int matches = 0;
        int comparisons = 50_000;

        for (int comparison = 0; comparison < comparisons; comparison++) {
            String source = randomText(random, random.nextInt(40));
            String target = randomlyEdited(random, source, random.nextInt(source.length() / 2 + 2));

            int longestLength = Math.max(source.length(), target.length());
            double fullSimilarity = longestLength == 0
                ? 1.0
                : 1.0 - ((double) LevenshteinUtility.distance(source, target) / longestLength);
            boolean isMatch = LevenshteinUtility.isMatch(fullSimilarity);
            matches += isMatch ? 1 : 0;

            assertEquals(
                "'" + source + "' and '" + target + "'",
                isMatch ? fullSimilarity : 0.0,
                LevenshteinUtility.similarityIfMatch(source, target),
                EXACT);
        }

        assertTrue("Both outcomes should be covered", matches > comparisons / 10 && matches < comparisons * 9 / 10);
    }

    @Test
    public void similarityIfMatchHandlesEmptyText() {
        assertEquals(1.0, LevenshteinUtility.similarityIfMatch("", ""), EXACT);
        assertEquals(0.0, LevenshteinUtility.similarityIfMatch("", "Hello."), EXACT);
        assertEquals(0.0, LevenshteinUtility.similarityIfMatch("Hello.", ""), EXACT);
    }

    private static String randomText(Random random, int length) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.append(randomCharacter(random));
        }
        return text.toString();
    }

    private static String randomlyEdited(Random random, String source, int edits) {
        StringBuilder text = new StringBuilder(source);
        for (int edit = 0; edit < edits; edit++) {
            int position = random.nextInt(text.length() + 1);
            boolean canChangeExisting = position < text.length();
            int kind = random.nextInt(3);
            if (kind == 0 || !canChangeExisting) {
                text.insert(position, randomCharacter(random));
            } else if (kind == 1) {
                text.deleteCharAt(position);
            } else {
                text.setCharAt(position, randomCharacter(random));
            }
        }
        return text.toString();
    }

    private static char randomCharacter(Random random) {
        return ALPHABET.charAt(random.nextInt(ALPHABET.length()));
    }
}
