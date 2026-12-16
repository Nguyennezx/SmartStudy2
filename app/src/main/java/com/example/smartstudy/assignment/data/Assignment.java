package com.example.smartstudy.assignment.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Model bài tập ánh xạ bảng assignments kèm thông tin môn học từ subjects. */
public final class Assignment {
    public static final String PRIORITY_LOW = "low";
    public static final String PRIORITY_MEDIUM = "medium";
    public static final String PRIORITY_HIGH = "high";

    public static final String STATUS_TODO = "todo";
    public static final String STATUS_IN_PROGRESS = "in_progress";
    public static final String STATUS_DONE = "done";

    private final long id;
    private final long subjectId;
    @NonNull
    private final String subjectName;
    @NonNull
    private final String subjectColorHex;
    private final boolean subjectArchived;
    @NonNull
    private final String title;
    @Nullable
    private final String description;
    @Nullable
    private final Long dueAtMs;
    @NonNull
    private final String priority;
    @NonNull
    private final String status;
    @Nullable
    private final Long completedAtMs;
    @Nullable
    private final Integer remindBeforeMinutes;
    private final long createdAtMs;
    private final long updatedAtMs;

    public Assignment(
            long id,
            long subjectId,
            @NonNull String subjectName,
            @NonNull String subjectColorHex,
            boolean subjectArchived,
            @NonNull String title,
            @Nullable String description,
            @Nullable Long dueAtMs,
            @NonNull String priority,
            @NonNull String status,
            @Nullable Long completedAtMs,
            @Nullable Integer remindBeforeMinutes,
            long createdAtMs,
            long updatedAtMs) {
        this.id = id;
        this.subjectId = subjectId;
        this.subjectName = subjectName;
        this.subjectColorHex = subjectColorHex;
        this.subjectArchived = subjectArchived;
        this.title = title;
        this.description = description;
        this.dueAtMs = dueAtMs;
        this.priority = priority;
        this.status = status;
        this.completedAtMs = completedAtMs;
        this.remindBeforeMinutes = remindBeforeMinutes;
        this.createdAtMs = createdAtMs;
        this.updatedAtMs = updatedAtMs;
    }

    public long getId() {
        return id;
    }

    public long getSubjectId() {
        return subjectId;
    }

    @NonNull
    public String getSubjectName() {
        return subjectName;
    }

    @NonNull
    public String getSubjectColorHex() {
        return subjectColorHex;
    }

    public boolean isSubjectArchived() {
        return subjectArchived;
    }

    @NonNull
    public String getTitle() {
        return title;
    }

    @Nullable
    public String getDescription() {
        return description;
    }

    @Nullable
    public Long getDueAtMs() {
        return dueAtMs;
    }

    @NonNull
    public String getPriority() {
        return priority;
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    @Nullable
    public Long getCompletedAtMs() {
        return completedAtMs;
    }

    @Nullable
    public Integer getRemindBeforeMinutes() {
        return remindBeforeMinutes;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }

    public boolean isDone() {
        return STATUS_DONE.equals(status);
    }

    @NonNull
    public String reminderKey() {
        if (dueAtMs == null || remindBeforeMinutes == null) {
            return "";
        }
        return id + ":" + dueAtMs + ":" + remindBeforeMinutes;
    }
}
