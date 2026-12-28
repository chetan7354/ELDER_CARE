package com.carecircle.api.wellness;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WellnessDtos {
    private WellnessDtos() {}

    public enum Mood { HAPPY, NEUTRAL, SAD, STRESSED, ANXIOUS, LONELY }

    /** Which help screen to show after a note. Worked out on the spot and never stored. */
    public enum Support { CRISIS, EMERGENCY }

    public record ConsentRequest(
            @NotNull @Pattern(regexp = WellnessService.NOTICE_VERSION, message = "The privacy note has changed. Reload the page and read it again.") String noticeVersion,
            @AssertTrue(message = "This feature is for people aged 18 or over") boolean adult) {}

    public record MoodRequest(@NotNull Mood mood, @Size(max = 500) String note) {}

    public record MoodView(UUID id, Mood mood, String note, Instant createdAt) {}

    public record MoodSaved(MoodView entry, Support support) {}

    public record WellnessView(boolean consented, Instant consentedAt, List<MoodView> moods) {}
}
