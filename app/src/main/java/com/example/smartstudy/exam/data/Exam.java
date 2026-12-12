package com.example.smartstudy.exam.data;

/** Một kỳ thi diễn ra một lần. Thời điểm lưu epoch millis theo schema chung. */
public final class Exam {
    public final long id;
    public final long subjectId;
    public final String title;
    public final long startsAt;
    public final int durationMinutes;
    public final String location;
    public final String note;
    public final Integer reminderMinutes;
    public final boolean cancelled;
    public String subjectName = "";
    public String colorHex = "#6C7EE1";
    public Long semesterId;
    public String semesterName;
    public boolean subjectArchived;

    public Exam(long id, long subjectId, String title, long startsAt, int durationMinutes,
                String location, String note, Integer reminderMinutes, boolean cancelled) {
        this.id = id;
        this.subjectId = subjectId;
        this.title = title;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.location = location;
        this.note = note;
        this.reminderMinutes = reminderMinutes;
        this.cancelled = cancelled;
    }

    public long endsAt() {
        return startsAt + durationMinutes * 60000L;
    }

    public String reminderKey() {
        return id + "/" + subjectId + "/" + startsAt + "/" + durationMinutes + "/" + reminderMinutes;
    }
}
