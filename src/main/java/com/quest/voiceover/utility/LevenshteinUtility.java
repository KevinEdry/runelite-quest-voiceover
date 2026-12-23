package com.quest.voiceover.utility;

public class LevenshteinUtility {

    private static final double MATCH_THRESHOLD = 0.70;
    private static final double NO_MATCH = 0.0;
    private static final int CHARACTER_GROUPS = 64;

    public static int distance(String source, String target) {
        if (source.length() < target.length()) {
            String swap = source;
            source = target;
            target = swap;
        }

        int[] previousRow = new int[target.length() + 1];
        int[] currentRow = new int[target.length() + 1];

        for (int targetIndex = 0; targetIndex <= target.length(); targetIndex++) {
            previousRow[targetIndex] = targetIndex;
        }

        for (int sourceIndex = 1; sourceIndex <= source.length(); sourceIndex++) {
            currentRow[0] = sourceIndex;
            for (int targetIndex = 1; targetIndex <= target.length(); targetIndex++) {
                int cost = source.charAt(sourceIndex - 1) == target.charAt(targetIndex - 1) ? 0 : 1;
                currentRow[targetIndex] = Math.min(
                    Math.min(previousRow[targetIndex] + 1, currentRow[targetIndex - 1] + 1),
                    previousRow[targetIndex - 1] + cost
                );
            }
            int[] swap = previousRow;
            previousRow = currentRow;
            currentRow = swap;
        }

        return previousRow[target.length()];
    }

    /**
     * Lines are compared with every recording of a character while the game waits, and almost
     * none of them match, so this gives up as soon as a match is out of reach.
     *
     * @return the similarity from 0 to 1, or 0 when it is too low to be a match
     */
    public static double similarityIfMatch(String source, String target) {
        int longestLength = Math.max(source.length(), target.length());
        int maximumDistance = maximumMatchingDistance(longestLength);
        if (minimumDistance(source, target) > maximumDistance) {
            return NO_MATCH;
        }

        int distance = distanceUpTo(maximumDistance, source, target);
        return distance > maximumDistance ? NO_MATCH : similarity(distance, longestLength);
    }

    public static boolean isMatch(double similarity) {
        return similarity >= MATCH_THRESHOLD;
    }

    public static int shortestMatchingLength(String text) {
        return (int) Math.floor(text.length() * MATCH_THRESHOLD);
    }

    public static int longestMatchingLength(String text) {
        return (int) Math.ceil(text.length() / MATCH_THRESHOLD);
    }

    private static double similarity(int distance, int longestLength) {
        return longestLength == 0 ? 1.0 : 1.0 - ((double) distance / longestLength);
    }

    private static int maximumMatchingDistance(int longestLength) {
        int distance = (int) Math.ceil(longestLength * (1 - MATCH_THRESHOLD));
        while (!isMatch(similarity(distance, longestLength))) {
            distance--;
        }
        return distance;
    }

    /**
     * One edit can remove at most one surplus character from each text, so the texts are at
     * least as far apart as the larger surplus. Characters that share a group only lower it.
     */
    private static int minimumDistance(String source, String target) {
        int[] surplusByGroup = new int[CHARACTER_GROUPS];
        for (int index = 0; index < source.length(); index++) {
            surplusByGroup[source.charAt(index) % CHARACTER_GROUPS]++;
        }
        for (int index = 0; index < target.length(); index++) {
            surplusByGroup[target.charAt(index) % CHARACTER_GROUPS]--;
        }

        int sourceSurplus = 0;
        int targetSurplus = 0;
        for (int surplus : surplusByGroup) {
            sourceSurplus += Math.max(surplus, 0);
            targetSurplus += Math.max(-surplus, 0);
        }
        return Math.max(sourceSurplus, targetSurplus);
    }

    /**
     * Cells further than the maximum distance from the diagonal can't be part of a close
     * enough match, so only the cells around it are calculated.
     *
     * @return the distance, or any larger number than the maximum when it is exceeded
     */
    private static int distanceUpTo(int maximumDistance, String source, String target) {
        int tooFar = maximumDistance + 1;
        int[] previousRow = new int[target.length() + 1];
        int[] currentRow = new int[target.length() + 1];

        for (int targetIndex = 0; targetIndex <= target.length(); targetIndex++) {
            previousRow[targetIndex] = Math.min(targetIndex, tooFar);
        }

        for (int sourceIndex = 1; sourceIndex <= source.length(); sourceIndex++) {
            int firstTargetIndex = Math.max(1, sourceIndex - maximumDistance);
            int lastTargetIndex = Math.min(target.length(), sourceIndex + maximumDistance);
            int closestInRow = tooFar;

            currentRow[firstTargetIndex - 1] = firstTargetIndex == 1 ? Math.min(sourceIndex, tooFar) : tooFar;
            for (int targetIndex = firstTargetIndex; targetIndex <= lastTargetIndex; targetIndex++) {
                int cost = source.charAt(sourceIndex - 1) == target.charAt(targetIndex - 1) ? 0 : 1;
                currentRow[targetIndex] = Math.min(
                    Math.min(previousRow[targetIndex] + 1, currentRow[targetIndex - 1] + 1),
                    previousRow[targetIndex - 1] + cost
                );
                closestInRow = Math.min(closestInRow, currentRow[targetIndex]);
            }
            if (closestInRow > maximumDistance) {
                return tooFar;
            }
            if (lastTargetIndex < target.length()) {
                currentRow[lastTargetIndex + 1] = tooFar;
            }

            int[] swap = previousRow;
            previousRow = currentRow;
            currentRow = swap;
        }

        return previousRow[target.length()];
    }
}
