package com.example.smartstudy.auth;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.smartstudy.BuildConfig;
import com.example.smartstudy.R;
import com.example.smartstudy.device.ble.BleSession;
import com.example.smartstudy.device.ble.SmartStudyBleClient;
import com.example.smartstudy.study.ui.StudySettingsActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Locale;

/** Shows account profile, preferences, password reset, and sign-out; cloud sync runs silently. */
public class ProfileActivity extends AppCompatActivity {
    private FirestoreCloudSync cloudSync;
    private View guestContainer;
    private View signedInContainer;
    private TextView avatarInitial;
    private TextView displayNameView;
    private TextView emailView;
    private TextView rememberStatusView;
    private View logoutBtn;
    private boolean logoutBusy;

    // Khởi tạo màn hình Tài khoản và gắn sự kiện mở Chỉnh sửa hồ sơ, Đổi mật khẩu, Cài đặt và Đăng xuất.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_profile);
        View root = findViewById(R.id.profile_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        cloudSync = new FirestoreCloudSync(this);
        guestContainer = findViewById(R.id.profile_guest_container);
        signedInContainer = findViewById(R.id.profile_signed_in_container);
        avatarInitial = findViewById(R.id.profile_avatar_initial);
        displayNameView = findViewById(R.id.profile_display_name);
        emailView = findViewById(R.id.profile_email);
        rememberStatusView = findViewById(R.id.profile_remember_status);
        logoutBtn = findViewById(R.id.profile_logout_btn);

        findViewById(R.id.profile_back).setOnClickListener(v -> finish());
        findViewById(R.id.profile_study_settings).setOnClickListener(v ->
                startActivity(new Intent(this, StudySettingsActivity.class)));
        findViewById(R.id.profile_notifications).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        ((TextView) findViewById(R.id.profile_version)).setText(
                getString(R.string.profile_version_label, BuildConfig.VERSION_NAME));
        findViewById(R.id.profile_guest_login_btn).setOnClickListener(v ->
                startActivity(new Intent(this, AuthActivity.class)
                        .putExtra(AuthActivity.EXTRA_FROM_MAIN, true)));
        findViewById(R.id.profile_edit_info).setOnClickListener(v ->
                startActivity(new Intent(this, EditProfileActivity.class)));
        findViewById(R.id.profile_reset_password_btn).setOnClickListener(v -> openPasswordReset());
        findViewById(R.id.profile_about).setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.account_about)
                        .setMessage(getString(R.string.account_about_message, BuildConfig.VERSION_NAME))
                        .setPositiveButton(android.R.string.ok, null).show());
        logoutBtn.setOnClickListener(v -> confirmLogout());

        renderUser();
    }

    // Vẽ lại thông tin người dùng và âm thầm đồng bộ dữ liệu nếu có thay đổi khi quay lại màn hình.
    @Override
    protected void onResume() {
        super.onResume();
        renderUser();
        if (!logoutBusy && AuthSession.isLoggedIn(this)) {
            cloudSync.syncIfDirty(null);
        }
    }

    // Hiển thị giao diện theo trạng thái Chế độ khách hoặc Đã đăng nhập (avatar, tên, trường, mục tiêu, bio).
    private void renderUser() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        ImageView avatarImage = findViewById(R.id.profile_avatar_image);
        TextView academicLine = findViewById(R.id.profile_academic_line);
        TextView bioLine = findViewById(R.id.profile_bio_line);

        logoutBtn.setVisibility(user == null ? View.GONE : View.VISIBLE);
        findViewById(R.id.profile_guest_avatar_icon).setVisibility(user == null ? View.VISIBLE : View.GONE);
        findViewById(R.id.profile_account_badge).setVisibility(user == null ? View.GONE : View.VISIBLE);
        if (user == null) {
            guestContainer.setVisibility(View.VISIBLE);
            signedInContainer.setVisibility(View.GONE);
            avatarInitial.setVisibility(View.GONE);
            avatarImage.setVisibility(View.GONE);
            academicLine.setVisibility(View.GONE);
            bioLine.setVisibility(View.GONE);
            displayNameView.setText(R.string.account_guest_name);
            emailView.setText(R.string.account_guest_local);
            return;
        }
        guestContainer.setVisibility(View.GONE);
        signedInContainer.setVisibility(View.VISIBLE);
        String name = user.effectiveName();
        String initial = name.isEmpty() ? "S" : new String(Character.toChars(name.codePointAt(0)))
                .toUpperCase(Locale.getDefault());
        avatarInitial.setText(initial);

        ProfileMetadataStore.Data meta = ProfileMetadataStore.load(this);
        Bitmap avatarBitmap = meta.avatarPath.isEmpty() ? null : BitmapFactory.decodeFile(meta.avatarPath);
        if (avatarBitmap != null) {
            avatarImage.setImageBitmap(avatarBitmap);
            avatarImage.setVisibility(View.VISIBLE);
            avatarInitial.setVisibility(View.GONE);
        } else {
            avatarImage.setVisibility(View.GONE);
            avatarInitial.setVisibility(View.VISIBLE);
        }

        displayNameView.setText(name);
        emailView.setText(user.email);

        String academic = meta.formattedAcademicLine();
        if (academic.isEmpty()) {
            academicLine.setVisibility(View.GONE);
        } else {
            academicLine.setText(academic);
            academicLine.setVisibility(View.VISIBLE);
        }

        ((TextView) findViewById(R.id.profile_account_badge)).setText(
                getString(R.string.profile_goal_badge, meta.dailyGoalMinutes));

        if (meta.bio.isEmpty()) {
            bioLine.setVisibility(View.GONE);
        } else {
            bioLine.setText(meta.bio);
            bioLine.setVisibility(View.VISIBLE);
        }

        rememberStatusView.setVisibility(View.GONE);
    }

    // Khóa/mở nút Đăng xuất trong lúc đang đồng bộ trước khi thoát tài khoản.
    private void setLogoutBusy(boolean busy) {
        logoutBusy = busy;
        logoutBtn.setEnabled(!busy);
        logoutBtn.setAlpha(busy ? 0.55f : 1f);
    }

    // Mở màn hình Đổi mật khẩu (dùng chung ForgotPasswordActivity) với sẵn email của tài khoản.
    private void openPasswordReset() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        if (user == null || user.email.isEmpty()) return;
        startActivity(new Intent(this, ForgotPasswordActivity.class)
                .putExtra(ForgotPasswordActivity.EXTRA_EMAIL, user.email)
                .putExtra(ForgotPasswordActivity.EXTRA_FROM_PROFILE, true));
    }

    // Hiện hộp thoại xác nhận trước khi thực hiện đăng xuất.
    private void confirmLogout() {
        if (logoutBusy) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_logout_confirm_title)
                .setMessage(R.string.profile_logout_confirm_message)
                .setPositiveButton(R.string.profile_logout, (dialog, which) -> performLogout())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Đồng bộ bản dữ liệu mới nhất lên Cloud trước khi đăng xuất; nếu lỗi mạng thì hỏi lại, không xóa nhầm data.
    private void performLogout() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        SmartStudyBleClient ble = BleSession.peek();
        if (ble != null) {
            ble.flushSessionCheckpoint();
        }
        setLogoutBusy(true);
        if (user != null && cloudSync.isConfigured()) {
            cloudSync.uploadNow(user, (success, message) -> {
                if (isFinishing() || isDestroyed()) return;
                if (success) {
                    finishLogoutNow();
                } else {
                    setLogoutBusy(false);
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.profile_logout_sync_failed_title)
                            .setMessage(R.string.profile_logout_sync_failed_message)
                            .setPositiveButton(R.string.profile_logout_retry_sync, (d, w) -> performLogout())
                            .setNeutralButton(R.string.profile_logout_force, (d, w) -> finishLogoutNow())
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            });
        } else {
            finishLogoutNow();
        }
    }

    // Xóa sạch dữ liệu cục bộ + phiên đăng nhập và chuyển về AuthActivity (xóa Back Stack).
    private void finishLogoutNow() {
        LocalDataSnapshot.clearAllUserData(this);
        AuthSession.logout(this);
        Toast.makeText(this, R.string.profile_logged_out, Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(this, AuthActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
