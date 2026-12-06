package com.example.smartstudy.device;

import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.net.Uri;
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
import com.example.smartstudy.device.ble.PostureSample;
import com.example.smartstudy.device.ble.SmartStudyBleClient;
import com.example.smartstudy.device.ui.PostureView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;

public class DeviceFragment extends Fragment {
    private DeviceViewModel mViewModel;
    private boolean rendering;
    private boolean showRaw;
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
        Slider slider = view.findViewById(R.id.device_angle_slider);
        MaterialSwitch demoSwitch = view.findViewById(R.id.device_demo_switch);
        slider.addOnChangeListener((control, value, fromUser) -> {
            if (fromUser) mViewModel.setAngle(Math.round(value));
        });
        demoSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) mViewModel.setEnabled(checked);
        });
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
        mViewModel.startScan();
    }

    private void showSettingsMessage(int message, boolean appSettings) {
        View view = getView();
        if (view == null) return;
        Snackbar.make(view, message, Snackbar.LENGTH_LONG).setAction(R.string.ble_open_settings, ignored -> {
            Intent intent = appSettings ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + requireContext().getPackageName()))
                    : new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            startActivity(intent);
        }).show();
    }

    private void showMessage(int message) {
        if (getView() != null) Snackbar.make(getView(), message, Snackbar.LENGTH_LONG).show();
    }

    private void render(View view) {
        DeviceViewModel.PreviewState preview = mViewModel.getState().getValue();
        SmartStudyBleClient.State ble = mViewModel.getBle().getState().getValue();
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
        PostureSample sample = ble.phase == SmartStudyBleClient.Phase.READY ? ble.sample : null;
        int color;
        if (demo) {
            setText(status, preview.outsideThreshold() ? R.string.device_outside : R.string.device_stable);
            setText(angle, getString(R.string.device_angle_value, preview.relativeAngle()));
            color = preview.outsideThreshold() ? 0xFFB85B2A : 0xFF267B69;
            setText(text(view, R.id.device_angle_caption), R.string.device_angle_caption);
            posture.setPose(preview.angle, preview.baseline, preview.outsideThreshold(), true);
        } else {
            boolean evaluating = sample != null && !sample.moving && sample.knownLabel();
            color = !evaluating ? 0xFF68728F : sample.upright() ? 0xFF267B69 : 0xFFB85B2A;
            setText(status, sample == null ? R.string.device_no_data
                    : sample.moving ? R.string.ble_moving : labelResource(sample.label));
            setText(angle, sample == null ? getString(R.string.device_empty_angle)
                    : getString(R.string.ble_angle_value, sample.upperPitch));
            setText(text(view, R.id.device_angle_caption), sample == null
                    ? R.string.ble_no_data_caption : R.string.ble_live_caption);
            // Keep numeric readings exact. Only the side-view illustration is limited to its display range.
            posture.setPose(sample == null ? 0 : Math.max(-30, Math.min(60, sample.upperPitch)),
                    0, evaluating && !sample.upright(), sample != null, evaluating);
        }
        if (status.getCurrentTextColor() != color) status.setTextColor(color);
        if (angle.getCurrentTextColor() != color) angle.setTextColor(color);
        setText(text(view, R.id.device_sensor_angles), sample == null
                ? getString(R.string.ble_sensor_angles_empty)
                : getString(R.string.ble_sensor_angles, sample.upperPitch, sample.lowerPitch));
        setText(text(view, R.id.device_ai_result), sample == null ? getString(R.string.ble_ai_empty)
                : sample.moving ? getString(R.string.ble_moving_detail)
                : getString(R.string.ble_ai_result, getString(labelResource(sample.label)), sample.confidence));
        if (showRaw) setText(text(view, R.id.device_raw_line), ble.rawLine.isEmpty()
                ? getString(R.string.ble_raw_empty) : ble.rawLine);
        view.findViewById(R.id.device_raw_line).setVisibility(showRaw ? View.VISIBLE : View.GONE);
        if (demo) {
            setText(text(view, R.id.device_raw_angle), getString(R.string.device_raw_angle, preview.angle, preview.baseline));
            setText(text(view, R.id.device_threshold), getString(R.string.device_threshold, preview.threshold));
            setText(text(view, R.id.device_delay), getString(R.string.device_delay, preview.delaySeconds));
        }
        MaterialButton calibrate = view.findViewById(R.id.device_calibrate);
        boolean pending = ble.calibration == SmartStudyBleClient.Calibration.SENDING
                || ble.calibration == SmartStudyBleClient.Calibration.SENT;
        calibrate.setEnabled(demo || (ble.phase == SmartStudyBleClient.Phase.READY && !pending
                && (sample == null || !sample.moving)));
        setText(calibrate, demo ? R.string.device_calibrate : R.string.ble_calibrate);
        TextView calibrationStatus = text(view, R.id.device_calibration_status);
        calibrationStatus.setVisibility(demo ? View.GONE : View.VISIBLE);
        int message = R.string.ble_calibrate_hint;
        switch (ble.calibration) {
            case SENDING: message = R.string.ble_calibrate_sending; break;
            case SENT: message = R.string.ble_calibrate_sent; break;
            case ACKNOWLEDGED: message = R.string.ble_calibrate_ack; break;
            case UNCONFIRMED: message = R.string.ble_calibrate_unconfirmed; break;
            default: break;
        }
        setText(calibrationStatus, message);
        setText(text(view, R.id.device_footer), demo ? R.string.device_no_history : R.string.ble_live_note);
        rendering = false;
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
                button.setTextColor(0xFF5462CF);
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
            case "ngoi_thang": return R.string.ble_upright;
            case "gu_nhe": return R.string.ble_mild_slouch;
            case "gu_nang": return R.string.ble_severe_slouch;
            case "nghieng_trai": return R.string.ble_left_lean;
            case "nghieng_phai": return R.string.ble_right_lean;
            default: return R.string.ble_unknown_posture;
        }
    }

    private void showSettingDialog(boolean threshold) {
        DeviceViewModel.PreviewState state = mViewModel.getState().getValue();
        int[] values = threshold ? new int[]{5, 10, 15, 20, 25, 30} : new int[]{1, 3, 5, 10};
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
        if (mViewModel != null && !requireActivity().isChangingConfigurations()) mViewModel.stopBleInBackground();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("device.showRaw", showRaw);
        if (mViewModel != null) mViewModel.save(outState);
    }
}
