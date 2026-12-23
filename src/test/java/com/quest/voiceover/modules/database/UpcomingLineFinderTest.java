package com.quest.voiceover.modules.database;

import com.quest.voiceover.modules.database.functions.LevenshteinFunction;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class UpcomingLineFinderTest {

    private static final String QUEST = "Cook's Assistant";
    private static final String OTHER_QUEST = "Druidic Ritual";
    private static final String MALE = "Player Male";
    private static final String FEMALE = "Player Female";

    private Connection connection;
    private boolean linePositionsAvailable = true;
    private UpcomingLineFinder upcomingLineFinder;

    @Before
    public void createDatabase() throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:");
        LevenshteinFunction.register(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE dialogs (quest TEXT, character TEXT, text TEXT, uri TEXT, position INTEGER)");
        }

        insertLine(QUEST, "Cook", "What am I to do?", "cook-1", 0);
        insertPlayerLine(QUEST, "What's wrong?", "wrong", 1);
        insertLine(QUEST, "Cook", "I've forgotten the ingredients.", "cook-2", 2);
        insertPlayerLine(QUEST, "I'm always happy to help a cook in distress.", "help", 3);
        insertLine(QUEST, "Cook", "Oh thank you, thank you.", "cook-3", 4);
        insertLine(QUEST, "Cook", "This line has no known position.", "cook-4", null);
        insertLine(OTHER_QUEST, "Kaqemeex", "Hello there.", "druid-1", 2);
        insertPlayerLine(OTHER_QUEST, "I must be going now.", "going", 3);

        upcomingLineFinder = new UpcomingLineFinder(new DatabaseManager() {
            @Override
            public boolean hasLinePositions() {
                return linePositionsAvailable;
            }

            @Override
            public PreparedStatement prepareStatement(String query) throws SQLException {
                return connection.prepareStatement(query);
            }
        });
    }

    @After
    public void closeDatabase() throws SQLException {
        connection.close();
    }

    @Test
    public void findsFollowingLinesInOrderForTheVoicedPlayerOnly() {
        assertEquals(
            List.of("wrong-male", "cook-2", "help-male"),
            upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "What am I to do?", MALE, 3));
        assertEquals(
            List.of("wrong-female", "cook-2", "help-female"),
            upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "What am I to do?", FEMALE, 3));
    }

    @Test
    public void skipsPlayerLinesWhenThePlayerIsSilent() {
        assertEquals(
            List.of("cook-2", "cook-3"),
            upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "What am I to do?", null, 5));
    }

    @Test
    public void findsNothingAfterALineWithoutAPosition() {
        assertEquals(List.of(), upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "This line has no known position.", MALE, 5));
        assertEquals(List.of(), upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "Not a line.", MALE, 5));
    }

    @Test
    public void findsThePlayerLineForAnOption() {
        assertEquals(List.of("wrong-male"), upcomingLineFinder.findSoundsForOption(QUEST, MALE, "What's wrong?", MALE));
    }

    @Test
    public void findsThePlayerLineForAnOptionWordedDifferently() {
        assertEquals(
            List.of("help-female"),
            upcomingLineFinder.findSoundsForOption(QUEST, FEMALE, "I'm happy to help a cook in distress.", FEMALE));
    }

    @Test
    public void findsTheReplyToAnOptionWhenThePlayerIsSilent() {
        assertEquals(List.of("cook-2"), upcomingLineFinder.findSoundsForOption(QUEST, MALE, "What's wrong?", null));
    }

    @Test
    public void ignoresOptionsFromOtherQuestsAndUnrelatedText() {
        assertEquals(List.of(), upcomingLineFinder.findSoundsForOption(QUEST, MALE, "I must be going now.", MALE));
        assertEquals(List.of(), upcomingLineFinder.findSoundsForOption(QUEST, MALE, "Select an Option", MALE));
    }

    @Test
    public void findsNothingInADatabaseWithoutPositions() throws SQLException {
        linePositionsAvailable = false;
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE dialogs DROP COLUMN position");
        }

        assertEquals(List.of(), upcomingLineFinder.findSoundsAfterLine(QUEST, "Cook", "What am I to do?", MALE, 5));
        assertEquals(List.of(), upcomingLineFinder.findSoundsForOption(QUEST, MALE, "What's wrong?", MALE));
    }

    private void insertPlayerLine(String quest, String text, String sound, Integer position) throws SQLException {
        insertLine(quest, MALE, text, sound + "-male", position);
        insertLine(quest, FEMALE, text, sound + "-female", position);
    }

    private void insertLine(String quest, String character, String text, String sound, Integer position) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO dialogs VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, quest);
            statement.setString(2, character);
            statement.setString(3, text);
            statement.setString(4, sound);
            statement.setObject(5, position);
            statement.executeUpdate();
        }
    }
}
