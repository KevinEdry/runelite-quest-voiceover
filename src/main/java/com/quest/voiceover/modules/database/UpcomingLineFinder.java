package com.quest.voiceover.modules.database;

import com.quest.voiceover.utility.LevenshteinUtility;
import lombok.extern.slf4j.Slf4j;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Every query is limited to one quest: they run on the client thread, where searching all
 * quests would be slow enough to drop frames.
 */
@Slf4j
@Singleton
public class UpcomingLineFinder {

    private static final String VOICED_LINES_IN_ORDER =
        "AND (character NOT IN ('Player Male', 'Player Female') OR character = ?) " +
        "ORDER BY position LIMIT ?";

    private static final String LINES_AFTER_QUERY =
        "SELECT DISTINCT uri FROM dialogs WHERE quest = ? AND position > ? " + VOICED_LINES_IN_ORDER;

    private static final String LINES_FROM_QUERY =
        "SELECT DISTINCT uri FROM dialogs WHERE quest = ? AND position >= ? " + VOICED_LINES_IN_ORDER;

    private static final String EXACT_POSITION_QUERY =
        "SELECT position FROM dialogs WHERE character = ? AND text = ? AND quest = ? AND position IS NOT NULL LIMIT 1";

    private static final String SIMILAR_POSITION_QUERY =
        "SELECT position, levenshtein_similarity_if_match(text, ?) AS similarity FROM dialogs " +
        "WHERE quest = ? AND position IS NOT NULL AND character = ? AND length(text) BETWEEN ? AND ? " +
        "ORDER BY similarity DESC LIMIT 1";

    private final DatabaseManager databaseManager;

    @Inject
    UpcomingLineFinder(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    /**
     * @param voicedPlayer the player character whose lines are voiced, or null when player lines stay silent
     */
    public List<String> findSoundsAfterLine(String quest, String character, String text, String voicedPlayer, int limit) {
        if (!databaseManager.hasLinePositions()) {
            return Collections.emptyList();
        }

        try {
            Integer position = findExactPosition(quest, character, text);
            if (position == null) {
                return Collections.emptyList();
            }
            return findSounds(LINES_AFTER_QUERY, quest, position, voicedPlayer, limit);
        } catch (SQLException e) {
            log.error("Failed to find upcoming voice lines", e);
            return Collections.emptyList();
        }
    }

    /**
     * Picking an option makes the player say it, so the option leads to the player's line, or
     * to the reply when player lines stay silent.
     *
     * @param voicedPlayer the player character whose lines are voiced, or null when player lines stay silent
     */
    public List<String> findSoundsForOption(String quest, String playerCharacter, String optionText, String voicedPlayer) {
        if (!databaseManager.hasLinePositions()) {
            return Collections.emptyList();
        }

        try {
            Integer position = findExactPosition(quest, playerCharacter, optionText);
            if (position == null) {
                position = findSimilarPosition(quest, playerCharacter, optionText);
            }
            if (position == null) {
                return Collections.emptyList();
            }
            return findSounds(LINES_FROM_QUERY, quest, position, voicedPlayer, 1);
        } catch (SQLException e) {
            log.error("Failed to find voice line for dialog option", e);
            return Collections.emptyList();
        }
    }

    private Integer findExactPosition(String quest, String character, String text) throws SQLException {
        try (PreparedStatement statement = databaseManager.prepareStatement(EXACT_POSITION_QUERY)) {
            statement.setString(1, character);
            statement.setString(2, text);
            statement.setString(3, quest);

            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getInt("position") : null;
            }
        }
    }

    private Integer findSimilarPosition(String quest, String character, String text) throws SQLException {
        try (PreparedStatement statement = databaseManager.prepareStatement(SIMILAR_POSITION_QUERY)) {
            statement.setString(1, text);
            statement.setString(2, quest);
            statement.setString(3, character);
            statement.setInt(4, LevenshteinUtility.shortestMatchingLength(text));
            statement.setInt(5, LevenshteinUtility.longestMatchingLength(text));

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next() || !LevenshteinUtility.isMatch(resultSet.getDouble("similarity"))) {
                    return null;
                }
                return resultSet.getInt("position");
            }
        }
    }

    private List<String> findSounds(String query, String quest, int position, String voicedPlayer, int limit) throws SQLException {
        List<String> sounds = new ArrayList<>();
        try (PreparedStatement statement = databaseManager.prepareStatement(query)) {
            statement.setString(1, quest);
            statement.setInt(2, position);
            statement.setString(3, voicedPlayer);
            statement.setInt(4, limit);

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    sounds.add(resultSet.getString("uri"));
                }
            }
        }
        return sounds;
    }
}
