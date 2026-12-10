package com.example.smartstudy.study.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.study.data.StudyRules;
import com.example.smartstudy.study.data.StudySettings;

/** Màn hình chỉnh sửa thời lượng Pomodoro và mục tiêu học mỗi ngày trong app_settings. */
public final class StudySettingsActivity extends AppCompatActivity {
    private StudySettingsViewModel viewModel;
    private EditText focusInput;
    private EditText shortBreakInput;
    private EditText longBreakInput;
    private EditText cyclesInput;
    private EditText dailyGoalInput;
    private TextView statusView;
    private View resetButton;
    private View saveButton;

    private boolean populated;
    private Bundle draft;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_study_settings);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.study_settings_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        draft = savedInstanceState;
        focusInput = findViewById(R.id.study_settings_focus_input);
        shortBreakInput = findViewById(R.id.study_settings_short_break_input);
        longBreakInput = findViewById(R.id.study_settings_long_break_input);
        cyclesInput = findViewById(R.id.study_settings_cycles_input);
        dailyGoalInput = findViewById(R.id.study_settings_daily_goal_input);
        statusView = findViewById(R.id.study_settings_status);
        resetButton = findViewById(R.id.study_settings_reset);
        saveButton = findViewById(R.id.study_settings_save);

        viewModel = new ViewModelProvider(this).get(StudySettingsViewModel.class);

        findViewById(R.id.study_settings_back).setOnClickListener(v -> {
            if (!viewModel.isSaving()) {
                finish();
            }
        });
        resetButton.setOnClickListener(v -> applySettings(StudySettings.defaults()));
        saveButton.setOnClickListener(v -> save());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!viewModel.isSaving()) {
                    finish();
                }
            }
        });

        viewModel.settings().observe(this, loaded -> {
            if (loaded == null || populated) {
                return;
            }
            if (draft != null) {
                focusInput.setText(draft.getString("focus", String.valueOf(loaded.getFocusMinutes())));
                shortBreakInput.setText(draft.getString("short_break", String.valueOf(loaded.getShortBreakMinutes())));
                longBreakInput.setText(draft.getString("long_break", String.valueOf(loaded.getLongBreakMinutes())));
                cyclesInput.setText(draft.getString("cycles", String.valueOf(loaded.getCyclesBeforeLongBreak())));
                dailyGoalInput.setText(draft.getString("daily_goal", String.valueOf(loaded.getDailyGoalMinutes())));
                draft = null;
            } else {
                applySettings(loaded);
            }
            populated = true;
            setControlsEnabled(true);
        });

        viewModel.saveResult().observe(this, result -> {
            if (result == null) {
                return;
            }
            if (result.success) {
                Toast.makeText(this, R.string.study_settings_saved, Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            } else {
                showStatus(result.error);
                viewModel.clearSaveResult();
                setControlsEnabled(true);
            }
        });

        setControlsEnabled(false);
        viewModel.load();
    }

    private void applySettings(StudySettings s) {
        focusInput.setText(String.valueOf(s.getFocusMinutes()));
        shortBreakInput.setText(String.valueOf(s.getShortBreakMinutes()));
        longBreakInput.setText(String.valueOf(s.getLongBreakMinutes()));
        cyclesInput.setText(String.valueOf(s.getCyclesBeforeLongBreak()));
        dailyGoalInput.setText(String.valueOf(s.getDailyGoalMinutes()));
        statusView.setVisibility(View.GONE);
    }

    private void save() {
        if (!populated || viewModel.isSaving()) {
            return;
        }
        try {
            int focus = parsePositive(focusInput, "Thời gian tập trung phải từ 1 đến 240 phút.");
            int shortBreak = parsePositive(shortBreakInput, "Thời gian nghỉ ngắn phải từ 1 đến 60 phút.");
            int longBreak = parsePositive(longBreakInput, "Thời gian nghỉ dài phải từ 1 đến 120 phút.");
            int cycles = parsePositive(cyclesInput, "Số chu kỳ trước nghỉ dài phải từ 1 đến 12.");
            int dailyGoal = parsePositive(dailyGoalInput, "Mục tiêu hằng ngày phải từ 1 đến 1440 phút.");

            StudyRules.validateSettings(focus, shortBreak, longBreak, cycles, dailyGoal);
            statusView.setVisibility(View.GONE);
            setControlsEnabled(false);
            viewModel.save(focus, shortBreak, longBreak, cycles, dailyGoal);
        } catch (IllegalArgumentException invalid) {
            showStatus(invalid.getMessage());
        }
    }

    private static int parsePositive(EditText field, String errorMessage) {
        String text = field.getText().toString().trim();
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException(errorMessage);
        }
    }

    private void showStatus(String message) {
        if (message == null || message.trim().isEmpty()) {
            statusView.setVisibility(View.GONE);
        } else {
            statusView.setText(message);
            statusView.setVisibility(View.VISIBLE);
        }
    }

    private void setControlsEnabled(boolean enabled) {
        boolean active = enabled && !viewModel.isSaving();
        focusInput.setEnabled(active);
        shortBreakInput.setEnabled(active);
        longBreakInput.setEnabled(active);
        cyclesInput.setEnabled(active);
        dailyGoalInput.setEnabled(active);
        resetButton.setEnabled(active);
        saveButton.setEnabled(active);
        findViewById(R.id.study_settings_back).setEnabled(!viewModel.isSaving());
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        if (populated) {
            outState.putString("focus", focusInput.getText().toString());
            outState.putString("short_break", shortBreakInput.getText().toString());
            outState.putString("long_break", longBreakInput.getText().toString());
            outState.putString("cycles", cyclesInput.getText().toString());
            outState.putString("daily_goal", dailyGoalInput.getText().toString());
        } else if (draft != null) {
            outState.putAll(draft);
        }
        super.onSaveInstanceState(outState);
    }
}
