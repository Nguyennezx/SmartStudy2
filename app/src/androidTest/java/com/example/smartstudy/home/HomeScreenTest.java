package com.example.smartstudy.home;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.smartstudy.R;
import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.main.MainActivity;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import com.example.smartstudy.subject.data.SubjectDAO;

import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class HomeScreenTest {
    @Test public void tabsKeepTheStudyButtonVisibleAndRestoreSelection() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.home_tab_lessons)).check(matches(isSelected()));
            onView(withId(R.id.home_start_study)).check(matches(isDisplayed()));
            onView(withId(R.id.home_tab_exams)).perform(click()).check(matches(isSelected()));
            onView(withId(R.id.home_start_study)).check(matches(isDisplayed()));
            onView(withId(R.id.home_tab_tasks)).perform(click()).check(matches(isSelected()));

            scenario.recreate();

            onView(withId(R.id.home_tab_tasks)).check(matches(isSelected()));
            onView(withId(R.id.home_start_study)).check(matches(isDisplayed()));
        }
    }

    @Test public void homeAndCalendarShareDetailsAndConfirmDeletingTheSeries() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "Kiểm thử hộp thoại " + System.nanoTime();
        long subject = new SubjectDAO(context).insert(name, "Giảng viên mẫu", "#6C7EE1");
        ScheduleDAO dao = new ScheduleDAO(context);
        String zone = dao.getDefaultTimeZone();
        LocalDate date = LocalDate.now(ZoneId.of(zone));
        long id = 0;
        try {
            id = dao.save(new Schedule(0, subject, date.getDayOfWeek().getValue(),
                    0, 1440, date.toString(), date.toString(), zone, "A203", "Nhóm: 01", null));
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                waitFor(() -> onView(withId(R.id.home_featured)).check(matches(isDisplayed())));
                onView(withId(R.id.home_featured)).perform(click());
                assertLessonDetails(name);
                onView(withText(R.string.calendar_series_manage)).perform(click());
                onView(withText(R.string.calendar_delete_series)).perform(click());
                onView(withText(R.string.schedule_delete_message)).check(matches(isDisplayed()));
                onView(withId(android.R.id.button2)).perform(click());
                assertNotNull(dao.getById(id));

                onView(allOf(withText(R.string.home_view_schedule), isDisplayed())).perform(click());
                // Thẻ mẫu kéo dài cả ngày. Tiêu đề có thể nằm ngoài phần trục giờ đang cuộn tới.
                waitFor(() -> scenario.onActivity(activity -> {
                    ViewGroup timeline = activity.findViewById(R.id.schedule_timeline);
                    assertNotNull(timeline);
                    View lessonCard = null;
                    for (int index = 0; index < timeline.getChildCount(); index++) {
                        View child = timeline.getChildAt(index);
                        CharSequence label = child.getContentDescription();
                        if (label != null && label.toString().startsWith(name + ", ")) {
                            lessonCard = child;
                            break;
                        }
                    }
                    assertNotNull(lessonCard);
                    assertTrue(lessonCard.performClick());
                }));
                assertLessonDetails(name);
                onView(withText(R.string.calendar_series_manage)).perform(click());
                onView(withText(R.string.calendar_delete_series)).perform(click());
                onView(withId(android.R.id.button1)).perform(click());

                long scheduleId = id;
                waitFor(() -> assertNull(dao.getById(scheduleId)));
                assertTrue(new SubjectDAO(context).getActiveSubjects().stream()
                        .anyMatch(item -> item.getId() == subject));
            }
        } finally {
            if (id != 0) dao.delete(id);
            DatabaseHelper.getInstance(context).getWritableDatabase().delete("subjects", "id=?",
                    new String[]{String.valueOf(subject)});
        }
    }

    private void assertLessonDetails(String name) {
        onView(withId(R.id.occurrence_detail_title)).check(matches(withText(name)));
        onView(withId(R.id.occurrence_detail_teacher))
                .check(matches(withText("Giảng viên: Giảng viên mẫu")));
        onView(withId(R.id.occurrence_detail_group)).check(matches(withText("Nhóm: 01")));
    }

    private void waitFor(Runnable assertion) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (true) {
            try {
                assertion.run();
                return;
            } catch (NoMatchingViewException | AssertionError pending) {
                if (SystemClock.uptimeMillis() >= deadline) throw pending;
                SystemClock.sleep(100);
            }
        }
    }
}
