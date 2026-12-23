package com.quest.voiceover.utility;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class LevenshteinUtilityTest {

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
}
