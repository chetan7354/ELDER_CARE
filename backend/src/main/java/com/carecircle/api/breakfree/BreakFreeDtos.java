package com.carecircle.api.breakfree;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BreakFreeDtos {
    private BreakFreeDtos() {}

    public record ConsentRequest(
            @NotNull @Pattern(regexp = BreakFreeService.NOTICE_VERSION, message = "The privacy note has changed. Reload the page and read it again.") String noticeVersion,
            @AssertTrue(message = "This feature is for people aged 18 or over") boolean adult) {}

    public record HabitRequest(@NotBlank @Size(max = 60) String name) {}

    public record TaskRequest(@NotBlank @Size(max = 120) String title) {}

    public record TaskDone(@NotNull Boolean done) {}

    /** The app makes the id when the timer starts, so sending a finished session twice counts it once. */
    public record FocusRequest(@NotNull UUID id, @NotNull @Min(5) @Max(60) Integer minutes) {}

    /** Minutes the person typed in. CareCircle does not measure other apps. */
    public record ScreenMinutes(@NotNull @Min(0) @Max(1440) Integer socialMinutes, @Min(0) @Max(1440) Integer reelsMinutes) {}

    public record HabitView(UUID id, String name, List<LocalDate> doneDays) {}

    public record TaskView(UUID id, String title, boolean done) {}

    public record ScreenDay(LocalDate day, int socialMinutes, Integer reelsMinutes) {}

    /** Seven days ending on "to". Averages cover only the days that were filled in; null when none were. */
    public record Week(LocalDate from, LocalDate to, int habitTicks, int tasksDone, int focusMinutes,
            int screenDays, Integer averageSocialMinutes, Integer averageReelsMinutes) {}

    /** "days" are the last seven, oldest first. "weeks" are the last four, newest first. */
    public record BreakFreeView(boolean consented, Instant consentedAt, LocalDate today, List<LocalDate> days, List<HabitView> habits,
            List<TaskView> tasks, int focusMinutesToday, ScreenMinutes screenGoal, List<ScreenDay> screen, List<Week> weeks) {}
}
