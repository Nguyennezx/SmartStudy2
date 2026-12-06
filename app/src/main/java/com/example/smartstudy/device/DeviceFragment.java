package com.example.smartstudy.device;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.device.ble.BlePermissions;
import com.example.smartstudy.device.ble.PostureEvaluator;
import com.example.smartstudy.device.ble.PostureSample;
import com.example.smartstudy.device.ble.SessionTimeTracker;
import com.example.smartstudy.device.ble.SmartStudyBleClient;
import com.example.smartstudy.device.ui.PostureView;
import com.example.smartstudy.device.ui.RollBalanceView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DeviceFragment extends Fragment {
    private static final int COLOR_GOOD = 0xFF267B69;
    private static final int COLOR_DANGER = 0xFFC93232;
    private static final int COLOR_WARNING = 0xFFC86419;
    private static final int COLOR_RECLINE = 0xFF5462CF;
    private static final int COLOR_NEUTRAL = 0xFF68728F;

    private DeviceViewModel mViewModel;
    private boolean rendering;
    private boolean showRaw;
    private boolean askedNotificationOnConnect;
    private boolean startScanAfterNotificationPrompt;
    private int lastReminderCount;
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private final ActivityResultLauncher<String[]> bluetoothPermissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (!isAdded()) return;
                if (BlePermissions.granted(requireContext())) requestConnection();
                else showSettingsMessage(R.string.ble_permission_required, true);
            });
    private final ActivityResultLauncher<Intent> enableBluetooth = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (!isAdded() || mViewModel == null) return;
                if (mViewModel.getBle().bluetoothEnabled()) requestConnection();
                else showMessage(R.string.ble_bluetooth_off);
            });
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded() || mViewModel == null) return;
                boolean shouldScan = startScanAfterNotificationPrompt;
                startScanAfterNotificationPrompt = false;
                if (getView() != null) render(getView());
                if (shouldScan) mViewModel.startScan();
            });

    public static DeviceFragment newInstance() { return new DeviceFragment(); }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_device, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mViewModel = new ViewModelProvider(this).get(DeviceViewModel.class);
        mViewModel.restore(savedInstanceState);
        showRaw = savedInstanceState != null && savedInstanceState.getBoolean("device.showRaw", false);
        askedNotificationOnConnect = savedInstanceState != null
                && savedInstanceState.getBoolean("device.askedNotif", false);
        lastReminderCount = mViewModel.getBle().getState().getValue().reminderCount;

        Slider slider = view.findViewById(R.id.device_angle_slider);
        MaterialSwitch demoSwitch = view.findViewById(R.id.device_demo_switch);
        MaterialSwitch phoneAlertSwitch = view.findViewById(R.id.device_phone_alert_switch);

        slider.addOnChangeListener((control, value, fromUser) -> {
            if (fromUser) mViewModel.setAngle(Math.round(value));
        });
        demoSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) mViewModel.setEnabled(checked);
        });
        phoneAlertSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            mViewModel.getBle().setPhoneAlertEnabled(checked);
            if (checked && !BlePermissions.notificationsGranted(requireContext())) {
                requestNotificationPermission(false);
            }
        });
        view.findViewById(R.id.device_notif_permission_hint).setOnClickListener(button -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && !BlePermissions.notificationsGranted(requireContext())) {
                if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    requestNotificationPermission(false);
                } else {
                    // Open app settings if user previously denied permanently, or prompt if first time.
                    if (askedNotificationOnConnect) {
                        openAppSettings();
                    } else {
                        requestNotificationPermission(false);
                    }
                }
            }
        });
        view.findViewById(R.id.device_session_reset).setOnClickListener(button ->
                mViewModel.getBle().resetSessionStats());
        view.findViewById(R.id.device_connect).setOnClickListener(button -> {
            if (mViewModel.getBle().getState().getValue().active()) {
                mViewModel.getBle().disconnect(R.string.ble_disconnected);
            } else requestConnection();
        });
        view.findViewById(R.id.device_calibrate).setOnClickListener(button -> {
            if (mViewModel.getState().getValue().enabled) {
                mViewModel.calibrate();
                showMessage(R.string.device_calibrated);
            } else mViewModel.getBle().calibrate();
        });
        view.findViewById(R.id.device_reset_ble).setOnClickListener(button -> {
            mViewModel.getBle().resetCalibrationAndAlert();
            showMessage(R.string.ble_reset_sent);
        });
        view.findViewById(R.id.device_debug_toggle).setOnClickListener(button ->
                mViewModel.getBle().toggleDebugAccel());
        view.findViewById(R.id.device_alert_banner).setOnClickListener(button -> {
            SmartStudyBleClient.State ble = mViewModel.getBle().getState().getValue();
            if (ble != null && ble.reminderActive && !ble.sensorError && !ble.evaluation.alertActive) {
                mViewModel.getBle().dismissReminder();
            }
        });
        view.findViewById(R.id.device_reset_demo).setOnClickListener(button -> mViewModel.resetPose());
        view.findViewById(R.id.device_threshold).setOnClickListener(button -> showSettingDialog(true));
        view.findViewById(R.id.device_delay).setOnClickListener(button -> showSettingDialog(false));
        view.findViewById(R.id.device_raw_toggle).setOnClickListener(button -> {
            showRaw = !showRaw;
            render(view);
        });
        mViewModel.getState().observe(getViewLifecycleOwner(), ignored -> render(view));
        mViewModel.getBle().getState().observe(getViewLifecycleOwner(), ignored -> render(view));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getView() != null && mViewModel != null) render(getView());
    }

    private void requestConnection() {
        SmartStudyBleClient client = mViewModel.getBle();
        if (!client.supported()) { showMessage(R.string.ble_unsupported); return; }
        if (!BlePermissions.granted(requireContext())) {
            bluetoothPermissions.launch(BlePermissions.required());
            return;
        }
        if (!client.bluetoothEnabled()) {
            enableBluetooth.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        if (!client.locationEnabledIfRequired()) {
            showSettingsMessage(R.string.ble_location_required, false);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !askedNotificationOnConnect
                && !BlePermissions.notificationsGranted(requireContext())) {
            requestNotificationPermission(true);
            return;
        }
        mViewModel.startScan();
    }

    private void requestNotificationPermission(boolean thenScan) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (thenScan) mViewModel.startScan();
            return;
        }
        askedNotificationOnConnect = true;
        startScanAfterNotificationPrompt = thenScan;
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    private void openAppSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + requireContext().getPackageName())));
    }

    private void showSettingsMessage(int message, boolean appSettings) {
        View view = getView();
        if (view == null) return;
        Snackbar.make(view, message, Snackbar.LENGTH_LONG).setAction(R.string.ble_open_settings, ignored -> {
            if (appSettings) openAppSettings();
            else startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        }).show();
    }

    private void showMessage(int message) {
        if (getView() != null) Snackbar.make(getView(), message, Snackbar.LENGTH_LONG).show();
    }

    private void render(View view) {
        DeviceViewModel.PreviewState preview = mViewModel.getState().getValue();
        SmartStudyBleClient.State ble = mViewModel.getBle().getState().getValue();
        if (preview == null || ble == null) return;

        if (ble.reminderCount > lastReminderCount) {
            lastReminderCount = ble.reminderCount;
            showMessage(R.string.ble_reminder_banner);
        }

        boolean demo = preview.enabled;
        rendering = true;
        MaterialSwitch demoSwitch = view.findViewById(R.id.device_demo_switch);
        demoSwitch.setChecked(demo);
        demoSwitch.setEnabled(!ble.active());
        Slider slider = view.findViewById(R.id.device_angle_slider);
        if (slider.getValue() != preview.angle) slider.setValue(preview.angle);
        slider.setEnabled(demo);

        view.findViewById(R.id.device_demo_controls).setVisibility(demo ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.device_demo_settings).setVisibility(demo ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.device_live_data).setVisibility(demo ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.device_session_card).setVisibility(demo ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.device_metrics_strip).setVisibility(demo ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.device_reset_ble).setVisibility(demo ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.device_roll_balance).setVisibility(demo ? View.GONE : View.VISIBLE);

        setText(text(view, R.id.device_source), demo ? R.string.device_demo_source
                : ble.phase == SmartStudyBleClient.Phase.READY ? R.string.ble_live_source : R.string.device_no_source);
        setText(text(view, R.id.device_connection_status), ble.detail.isEmpty()
                ? getString(R.string.device_not_connected) : ble.detail);
        MaterialButton connect = view.findViewById(R.id.device_connect);
        setText(connect, ble.phase == SmartStudyBleClient.Phase.READY ? R.string.ble_disconnect
                : ble.active() ? R.string.ble_cancel
                : ble.phase == SmartStudyBleClient.Phase.IDLE ? R.string.ble_connect : R.string.ble_reconnect);
        renderCandidates(view, ble);

        TextView status = text(view, R.id.device_posture_status);
        TextView angle = text(view, R.id.device_angle);
        PostureView posture = view.findViewById(R.id.device_posture_view);
        RollBalanceView rollBalance = view.findViewById(R.id.device_roll_balance);
        PostureSample sample = ble.phase == SmartStudyBleClient.Phase.READY && !ble.sensorError
                ? ble.sample : null;
        PostureEvaluator.Result evaluation = ble.phase == SmartStudyBleClient.Phase.READY
                ? ble.evaluation : PostureEvaluator.Result.empty();

        int color;
        if (demo) {
            setText(status, preview.outsideThreshold() ? R.string.device_outside : R.string.device_stable);
            setText(angle, getString(R.string.device_angle_value, preview.relativeAngle()));
            color = preview.outsideThreshold() ? COLOR_WARNING : COLOR_GOOD;
            setText(text(view, R.id.device_angle_caption), R.string.device_angle_caption);
            posture.setPose(preview.angle, preview.baseline, preview.outsideThreshold(), true);
        } else {
            color = categoryColor(evaluation.category);
            setText(status, categoryLabel(evaluation.category));
            setText(angle, sample == null ? getString(R.string.device_empty_angle)
                    : getString(R.string.ble_angle_value, sample.upperPitch));
            if (ble.sensorError) {
                setText(text(view, R.id.device_angle_caption), R.string.ble_sensor_error);
            } else if (sample == null) {
                setText(text(view, R.id.device_angle_caption), R.string.ble_no_data_caption);
            } else if (evaluation.badPosture && !evaluation.alertActive) {
                float remaining = Math.max(0.1f,
                        (PostureEvaluator.ALERT_DELAY_MS - evaluation.badDurationMs) / 1000f);
                setText(text(view, R.id.device_angle_caption),
                        getString(R.string.ble_bad_countdown, remaining));
            } else {
                setText(text(view, R.id.device_angle_caption), R.string.ble_live_caption);
            }
            // Keep numeric readings exact. Only the side-view illustration is limited to its display range.
            posture.setPose(sample == null ? 0f : Math.max(-30f, Math.min(60f, sample.upperPitch)),
                    0f, categoryTone(evaluation.category), sample != null);
            rollBalance.setRoll(sample == null ? 0f : sample.upperRoll,
                    sample != null, evaluation.assessing());
        }
        if (status.getCurrentTextColor() != color) status.setTextColor(color);
        if (angle.getCurrentTextColor() != color) angle.setTextColor(color);

        renderAlertBanner(view, demo, ble, evaluation);
        renderSessionCard(view, ble);
        renderLiveData(view, ble, sample);

        if (demo) {
            setText(text(view, R.id.device_raw_angle),
                    getString(R.string.device_raw_angle, preview.angle, preview.baseline));
            setText(text(view, R.id.device_threshold),
                    getString(R.string.device_threshold, preview.threshold));
            setText(text(view, R.id.device_delay),
                    getString(R.string.device_delay, preview.delaySeconds));
        }

        boolean ready = ble.phase == SmartStudyBleClient.Phase.READY;
        boolean calibBusy = ble.calibration == SmartStudyBleClient.Calibration.SENDING
                || ble.calibration == SmartStudyBleClient.Calibration.SENT
                || ble.calibration == SmartStudyBleClient.Calibration.CALIBRATING;
        MaterialButton calibrate = view.findViewById(R.id.device_calibrate);
        calibrate.setEnabled(demo || (ready && !ble.sensorError && !calibBusy
                && (sample == null || !sample.moving)));
        setText(calibrate, demo ? R.string.device_calibrate : R.string.ble_calibrate);

        MaterialButton resetBle = view.findViewById(R.id.device_reset_ble);
        resetBle.setEnabled(ready);
        MaterialButton debugToggle = view.findViewById(R.id.device_debug_toggle);
        debugToggle.setEnabled(ready);
        setText(debugToggle, ble.debugAccelEnabled ? R.string.ble_debug_off : R.string.ble_debug_on);

        TextView calibrationStatus = text(view, R.id.device_calibration_status);
        calibrationStatus.setVisibility(demo ? View.GONE : View.VISIBLE);
        int calibMessage = calibrationMessage(ble.calibration);
        setText(calibrationStatus, calibMessage);
        int calibColor = ble.calibration == SmartStudyBleClient.Calibration.ERROR ? COLOR_DANGER
                : ble.calibration == SmartStudyBleClient.Calibration.NEEDS_CALIB ? COLOR_WARNING
                : ble.calibration == SmartStudyBleClient.Calibration.READY ? COLOR_GOOD
                : COLOR_NEUTRAL;
        if (calibrationStatus.getCurrentTextColor() != calibColor) {
            calibrationStatus.setTextColor(calibColor);
        }

        setText(text(view, R.id.device_footer), demo ? R.string.device_no_history : R.string.ble_live_note);
        rendering = false;
    }

    private void renderSessionCard(View view, SmartStudyBleClient.State ble) {
        SessionTimeTracker.Snapshot session = ble.session;
        setText(text(view, R.id.device_session_tracked),
                SessionTimeTracker.Snapshot.formatDuration(session.trackedMs));
        int trackedSubRes;
        if (ble.phase != SmartStudyBleClient.Phase.READY) {
            trackedSubRes = R.string.ble_session_waiting;
        } else if (ble.sensorError || session.pausedByMotion || ble.sample == null) {
            trackedSubRes = R.string.ble_session_paused;
        } else {
            trackedSubRes = R.string.ble_session_running;
        }
        setText(text(view, R.id.device_session_tracked_sub), trackedSubRes);

        setText(text(view, R.id.device_session_good),
                SessionTimeTracker.Snapshot.formatDuration(session.goodMs));
        int goodPercent = session.goodPercent();
        setText(text(view, R.id.device_session_percent), goodPercent < 0
                ? getString(R.string.ble_percent_empty)
                : getString(R.string.ble_percent_value, goodPercent));

        setText(text(view, R.id.device_session_bad),
                SessionTimeTracker.Snapshot.formatDuration(session.badMs));
        setText(text(view, R.id.device_session_alerts),
                getString(R.string.ble_session_alerts_count, session.alertCount));

        String remainingText = SessionTimeTracker.Snapshot.formatDuration(session.remainingToReminderMs());
        CharSequence reminderLine = session.lastReminderAtWallMs > 0L
                ? getString(R.string.ble_reminder_countdown_done,
                formatClock(session.lastReminderAtWallMs), remainingText)
                : getString(R.string.ble_reminder_countdown, remainingText);
        setText(text(view, R.id.device_reminder_timer), reminderLine);

        LinearProgressIndicator progress = view.findViewById(R.id.device_reminder_progress);
        int progressPct = session.reminderProgressPercent();
        if (progress.getProgress() != progressPct) progress.setProgress(progressPct);

        CharSequence calibLine = session.calibratedAtWallMs > 0L
                ? getString(R.string.ble_calib_time_at, formatClock(session.calibratedAtWallMs))
                : getString(R.string.ble_calib_time_none);
        setText(text(view, R.id.device_calibration_time), calibLine);

        MaterialButton resetSession = view.findViewById(R.id.device_session_reset);
        resetSession.setEnabled(session.trackedMs > 0L || session.alertCount > 0 || session.lastReminderAtWallMs > 0L);

        MaterialSwitch phoneAlertSwitch = view.findViewById(R.id.device_phone_alert_switch);
        if (phoneAlertSwitch.isChecked() != ble.phoneAlertEnabled) {
            phoneAlertSwitch.setChecked(ble.phoneAlertEnabled);
        }

        boolean showNotifHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !BlePermissions.notificationsGranted(requireContext());
        view.findViewById(R.id.device_notif_permission_hint)
                .setVisibility(showNotifHint ? View.VISIBLE : View.GONE);
    }

    private String formatClock(long wallMs) {
        return clockFormat.format(new Date(wallMs));
    }

    private void renderAlertBanner(View view, boolean demo, SmartStudyBleClient.State ble,
                                   PostureEvaluator.Result evaluation) {
        TextView banner = text(view, R.id.device_alert_banner);
        if (demo || ble.phase != SmartStudyBleClient.Phase.READY) {
            banner.setVisibility(View.GONE);
            return;
        }
        int bgColor = 0;
        int textColor = 0;
        int messageRes = 0;
        if (ble.sensorError) {
            bgColor = 0xFFFFE5E5;
            textColor = COLOR_DANGER;
            messageRes = R.string.ble_sensor_error_banner;
        } else if (evaluation.alertActive) {
            boolean lateral = evaluation.category == PostureEvaluator.Category.LEAN_LEFT
                    || evaluation.category == PostureEvaluator.Category.LEAN_RIGHT;
            bgColor = lateral ? 0xFFFFEDD5 : 0xFFFFE5E5;
            textColor = lateral ? COLOR_WARNING : COLOR_DANGER;
            messageRes = R.string.ble_alert_active_banner;
        } else if (ble.reminderActive) {
            bgColor = 0xFFE0E7FF;
            textColor = COLOR_RECLINE;
            messageRes = R.string.ble_reminder_banner;
        }
        if (messageRes == 0) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        setText(banner, messageRes);
        if (banner.getCurrentTextColor() != textColor) banner.setTextColor(textColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(12f * getResources().getDisplayMetrics().density);
        banner.setBackground(bg);
    }

    private void renderLiveData(View view, SmartStudyBleClient.State ble, PostureSample sample) {
        String emptyAngle = getString(R.string.device_empty_angle);
        setText(text(view, R.id.device_metric_upper), sample == null
                ? emptyAngle : getString(R.string.ble_angle_value, sample.upperPitch));
        setText(text(view, R.id.device_metric_lower), sample == null
                ? emptyAngle : getString(R.string.ble_angle_value, sample.lowerPitch));
        setText(text(view, R.id.device_metric_bend), sample == null
                ? emptyAngle : getString(R.string.ble_angle_value, sample.spineBend()));

        setText(text(view, R.id.device_sensor_angles), sample == null
                ? getString(R.string.ble_sensor_angles_empty)
                : getString(R.string.ble_sensor_angles,
                sample.upperRoll, sample.lowerRoll,
                sample.upperPitch, sample.lowerPitch, sample.spineBend()));

        CharSequence aiText;
        if (ble.sensorError) {
            aiText = getString(R.string.ble_sensor_error);
        } else if (sample == null) {
            aiText = getString(R.string.ble_ai_empty);
        } else if (sample.moving) {
            aiText = getString(R.string.ble_moving_detail);
        } else {
            aiText = getString(R.string.ble_ai_result,
                    getString(labelResource(sample.label)), sample.confidence);
        }
        setText(text(view, R.id.device_ai_result), aiText);

        TextView mpuView = text(view, R.id.device_mpu_status);
        if (ble.mpuStatus.isEmpty()) {
            mpuView.setVisibility(View.GONE);
        } else {
            mpuView.setVisibility(View.VISIBLE);
            setText(mpuView, getString(R.string.ble_mpu_status, ble.mpuStatus));
            int mpuColor = ble.sensorError ? COLOR_DANGER : COLOR_NEUTRAL;
            if (mpuView.getCurrentTextColor() != mpuColor) mpuView.setTextColor(mpuColor);
        }

        TextView debugView = text(view, R.id.device_debug_line);
        if (ble.debugAccelLine.isEmpty()) {
            debugView.setVisibility(View.GONE);
        } else {
            debugView.setVisibility(View.VISIBLE);
            setText(debugView, ble.debugAccelLine);
        }

        if (showRaw) {
            setText(text(view, R.id.device_raw_line), ble.rawLine.isEmpty()
                    ? getString(R.string.ble_raw_empty) : ble.rawLine);
        }
        view.findViewById(R.id.device_raw_line).setVisibility(showRaw ? View.VISIBLE : View.GONE);
    }

    private void renderCandidates(View view, SmartStudyBleClient.State state) {
        LinearLayout container = view.findViewById(R.id.device_scan_results);
        StringBuilder key = new StringBuilder();
        for (SmartStudyBleClient.NearbyDevice device : state.devices) {
            key.append(device.address).append(device.name).append(device.smartStudy);
        }
        if (!key.toString().equals(container.getTag())) {
            container.removeAllViews();
            for (SmartStudyBleClient.NearbyDevice device : state.devices) {
                MaterialButton button = new MaterialButton(requireContext());
                button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFEAF2FF));
                button.setText(getString(device.smartStudy ? R.string.ble_candidate_priority
                                : R.string.ble_candidate, device.name,
                        device.address.substring(Math.max(0, device.address.length() - 8))));
                button.setTextColor(COLOR_RECLINE);
                button.setAllCaps(false);
                button.setOnClickListener(ignored -> mViewModel.connect(device.address));
                container.addView(button, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            container.setTag(key.toString());
        }
        view.findViewById(R.id.device_scan_panel).setVisibility(state.devices.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static TextView text(View root, int id) { return root.findViewById(id); }

    private static void setText(TextView view, int resource) {
        setText(view, view.getContext().getText(resource));
    }

    private static void setText(TextView view, CharSequence value) {
        // Avoid asking the full screen to lay out again for unchanged labels on each BLE frame.
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private static int labelResource(String label) {
        switch (label) {
            case PostureSample.LABEL_UPRIGHT: return R.string.ble_upright;
            case PostureSample.LABEL_FORWARD: return R.string.ble_forward_slouch;
            case PostureSample.LABEL_LEFT: return R.string.ble_left_lean;
            case PostureSample.LABEL_RIGHT: return R.string.ble_right_lean;
            case PostureSample.LABEL_RECLINE: return R.string.ble_reclining;
            default: return R.string.ble_unknown_posture;
        }
    }

    private static int categoryLabel(PostureEvaluator.Category category) {
        switch (category) {
            case UPRIGHT: return R.string.ble_upright;
            case STRAIGHT_LEAN: return R.string.ble_straight_lean;
            case RECLINING: return R.string.ble_reclining;
            case FORWARD_SLOUCH: return R.string.ble_forward_slouch;
            case LEAN_LEFT: return R.string.ble_left_lean;
            case LEAN_RIGHT: return R.string.ble_right_lean;
            case MOVING: return R.string.ble_moving;
            case SENSOR_ERROR: return R.string.ble_sensor_error_status;
            case UNKNOWN: return R.string.ble_unknown_posture;
            default: return R.string.device_no_data;
        }
    }

    private static int categoryColor(PostureEvaluator.Category category) {
        switch (category) {
            case UPRIGHT:
            case STRAIGHT_LEAN:
                return COLOR_GOOD;
            case FORWARD_SLOUCH:
            case SENSOR_ERROR:
                return COLOR_DANGER;
            case LEAN_LEFT:
            case LEAN_RIGHT:
                return COLOR_WARNING;
            case RECLINING:
                return COLOR_RECLINE;
            default:
                return COLOR_NEUTRAL;
        }
    }

    private static PostureView.Tone categoryTone(PostureEvaluator.Category category) {
        switch (category) {
            case UPRIGHT:
            case STRAIGHT_LEAN:
                return PostureView.Tone.GOOD;
            case FORWARD_SLOUCH:
                return PostureView.Tone.DANGER;
            case LEAN_LEFT:
            case LEAN_RIGHT:
                return PostureView.Tone.WARNING;
            case RECLINING:
                return PostureView.Tone.RECLINE;
            default:
                return PostureView.Tone.NEUTRAL;
        }
    }

    private static int calibrationMessage(SmartStudyBleClient.Calibration calibration) {
        switch (calibration) {
            case NEEDS_CALIB: return R.string.ble_calibrate_needed;
            case SENDING: return R.string.ble_calibrate_sending;
            case SENT: return R.string.ble_calibrate_sent;
            case CALIBRATING: return R.string.ble_calibrate_calibrating;
            case READY: return R.string.ble_calibrate_ready;
            case ERROR: return R.string.ble_calibrate_error;
            case UNCONFIRMED: return R.string.ble_calibrate_unconfirmed;
            default: return R.string.ble_calibrate_hint;
        }
    }

    private void showSettingDialog(boolean threshold) {
        DeviceViewModel.PreviewState state = mViewModel.getState().getValue();
        int[] values = threshold ? new int[]{8, 10, 12, 15, 20, 25, 30} : new int[]{1, 3, 4, 5, 10};
        String[] labels = new String[values.length];
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            labels[i] = getString(threshold ? R.string.device_angle_value : R.string.device_seconds, values[i]);
            if (values[i] == (threshold ? state.threshold : state.delaySeconds)) selected = i;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(threshold ? R.string.device_threshold_title : R.string.device_delay_title)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    if (threshold) mViewModel.setThreshold(values[which]);
                    else mViewModel.setDelaySeconds(values[which]);
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    @Override public void onStop() {
        super.onStop();
        if (mViewModel != null && !requireActivity().isChangingConfigurations()) {
            mViewModel.stopScanInBackground();
        }
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("device.showRaw", showRaw);
        outState.putBoolean("device.askedNotif", askedNotificationOnConnect);
        if (mViewModel != null) mViewModel.save(outState);
    }
}
