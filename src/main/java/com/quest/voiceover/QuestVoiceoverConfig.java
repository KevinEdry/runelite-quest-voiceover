package com.quest.voiceover;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.client.config.*;

@ConfigGroup("quest.voiceover")
public interface QuestVoiceoverConfig extends Config
{
	@RequiredArgsConstructor
	enum PlayerVoice
	{
		AUTO_DETECT(null),
		MALE("Player Male"),
		FEMALE("Player Female");

		private final String characterName;

		public String getCharacterName(Client client)
		{
			if (characterName != null)
			{
				return characterName;
			}

			Player player = client.getLocalPlayer();
			if (player == null)
			{
				return MALE.characterName;
			}

			PlayerComposition composition = player.getPlayerComposition();
			if (composition == null)
			{
				return MALE.characterName;
			}

			return composition.getGender() == 1 ? FEMALE.characterName : MALE.characterName;
		}

		@Override
		public String toString()
		{
			if (this == AUTO_DETECT)
			{
				return "Auto-detect";
			}
			return name().charAt(0) + name().substring(1).toLowerCase();
		}
	}

	@RequiredArgsConstructor
	enum PlaybackSpeed
	{
		NORMAL(1.0, "1x"),
		FAST_1_25(1.25, "1.25x"),
		FAST_1_5(1.5, "1.5x"),
		FAST_1_75(1.75, "1.75x"),
		FAST_2(2.0, "2x");

		@Getter
		private final double multiplier;
		private final String label;

		@Override
		public String toString()
		{
			return label;
		}
	}

	@ConfigSection(
			name = "Voice",
			description = "Voice configuration options",
			position = 10,
			closedByDefault = false
	)
	String voiceSettings = "voiceSettings";

	@ConfigItem(
			keyName = "voicePlayerDialog",
			name = "Voice Player Dialog",
			description = "Plays voiceovers for your own character's lines. Disable to hear only NPC voices.",
			section = voiceSettings,
			position = 5
	)
	default boolean voicePlayerDialog()
	{
		return true;
	}

	@ConfigItem(
			keyName = "playerVoice",
			name = "Player Voice",
			description = "Voice used for your character's dialog.",
			section = voiceSettings,
			position = 6
	)
	default PlayerVoice playerVoice()
	{
		return PlayerVoice.AUTO_DETECT;
	}

	@ConfigSection(
			name = "Audio",
			description = "Audio playback settings",
			position = 5,
			closedByDefault = false
	)
	String audioSettings = "audioSettings";

	@ConfigSection(
			name = "Speech Highlighting",
			description = "Settings for speech highlighting",
			position = 20,
			closedByDefault = false
	)
	String speechHighlightingSettings = "speechHighlightingSettings";

	@ConfigSection(
			name = "Display",
			description = "Visual display settings",
			position = 30,
			closedByDefault = false
	)
	String displaySettings = "displaySettings";

	@Range(min = 1, max = 100)
	@ConfigItem(
			keyName = "volume",
			name = "Volume",
			description = "Volume control for the voiceover sounds.",
			position = 11,
			section = audioSettings
	)
	default int volume() {
		return 75;
	}

	@ConfigItem(
			keyName = "mute",
			name = "Mute",
			description = "Mutes the voiceover sound.",
			section = audioSettings,
			position = 12
	)
	default boolean mute()
	{
		return false;
	}

	@ConfigItem(
			keyName = "audioDucking",
			name = "Audio Ducking",
			description = "Lowers game audio while voiceover plays.",
			section = audioSettings,
			position = 13
	)
	default boolean audioDucking()
	{
		return true;
	}

	@Range(min = 0, max = 100)
	@ConfigItem(
			keyName = "audioDuckingAmount",
			name = "Ducking Amount",
			description = "How much to lower game audio (0 = mute, 100 = no change).",
			section = audioSettings,
			position = 14
	)
	default int audioDuckingAmount()
	{
		return 25;
	}

	@ConfigItem(
			keyName = "audioQueuing",
			name = "Audio Queuing",
			description = "Queue voiceovers instead of interrupting. Unfinished lines continue playing when advancing dialog.",
			section = audioSettings,
			position = 15
	)
	default boolean audioQueuing()
	{
		return true;
	}

	@ConfigItem(
			keyName = "finishLastLine",
			name = "Finish Last Line on Exit",
			description = "Interrupt earlier lines when advancing dialog, but let the final line finish playing after you leave the NPC. Overrides Audio Queuing.",
			section = audioSettings,
			position = 16
	)
	default boolean finishLastLine()
	{
		return false;
	}

	@ConfigItem(
			keyName = "playbackSpeed",
			name = "Playback Speed",
			description = "Speed up voiceover playback without changing pitch.",
			section = audioSettings,
			position = 17
	)
	default PlaybackSpeed playbackSpeed()
	{
		return PlaybackSpeed.NORMAL;
	}

	@ConfigItem(
			keyName = "preloadVoiceLines",
			name = "Preload Voice Lines",
			description = "Downloads the next few lines while you read, so they play without a delay.",
			section = audioSettings,
			position = 18
	)
	default boolean preloadVoiceLines()
	{
		return true;
	}

	@ConfigItem(
			keyName = "speechHighlighting",
			name = "Speech Highlighting",
			description = "Highlights dialog text word-by-word as it is spoken.",
			section = speechHighlightingSettings,
			position = 21
	)
	default boolean speechHighlighting()
	{
		return false;
	}

	@Alpha
	@ConfigItem(
			keyName = "speechHighlightColor",
			name = "Speech Highlight Color",
			description = "Color used to highlight words that have been spoken.",
			section = speechHighlightingSettings,
			position = 22
	)
	default java.awt.Color speechHighlightColor()
	{
		return new java.awt.Color(0xFF0054BA, true);
	}

	@ConfigItem(
			keyName = "showVoiceoverOverlay",
			name = "Show Voiceover Overlay",
			description = "Shows an overlay with playback controls when voiceover is playing.",
			section = displaySettings,
			position = 31
	)
	default boolean showVoiceoverOverlay()
	{
		return true;
	}

	@ConfigItem(
			keyName = "showVoicedIndicator",
			name = "Show Voiced Quest Indicator",
			description = "Shows [Voiced] prefix next to quests with voice acting in the quest list.",
			section = displaySettings,
			position = 32
	)
	default boolean showVoicedIndicator()
	{
		return true;
	}
}
