package com.example.smartstudy.auth;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.smartstudy.R;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

import java.util.Locale;

/** Dedicated screen for editing student profile photo, name, school/major, class/year, daily goal, and bio. */
public class EditProfileActivity extends AppCompatActivity {
    private FirebaseAuthVolleyClient authClient;
    private FirestoreCloudSync cloudSync;
    private TextView avatarInitial;
    private ImageView avatarImage;
    private View removeAvatarBtn;
    private TextInputEditText nameInput;
    private TextInputEditText schoolInput;
    private TextInputEditText classInput;
    private TextInputEditText goalInput;
    private TextInputEditText bioInput;
    private MaterialButton saveBtn;
    private View loadingSpinner;

    private final ActivityResultLauncher<String> pickImageLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;
                if (ProfileMetadataStore.saveAvatarFromUri(this, uri)) {
                    renderAvatar();
                    Toast.makeText(this, R.string.profile_avatar_saved, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, R.string.profile_avatar_failed, Toast.LENGTH_SHORT).show();
                }
            });

    // Khởi tạo màn hình Chỉnh sửa thông tin cá nhân, chọn ảnh đại diện và các nút chọn nhanh mục tiêu.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AuthSession.isLoggedIn(this)) {
            finish();
            return;
        }
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_edit_profile);
        View root = findViewById(R.id.edit_profile_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        authClient = new FirebaseAuthVolleyClient(this);
        cloudSync = new FirestoreCloudSync(this);
        avatarInitial = findViewById(R.id.edit_profile_avatar_initial);
        avatarImage = findViewById(R.id.edit_profile_avatar_image);
        removeAvatarBtn = findViewById(R.id.edit_profile_remove_avatar);
        nameInput = findViewById(R.id.edit_profile_name);
        schoolInput = findViewById(R.id.edit_profile_school);
        classInput = findViewById(R.id.edit_profile_class);
        goalInput = findViewById(R.id.edit_profile_goal);
        bioInput = findViewById(R.id.edit_profile_bio);
        saveBtn = findViewById(R.id.edit_profile_save_btn);
        loadingSpinner = findViewById(R.id.edit_profile_loading);

        findViewById(R.id.edit_profile_back).setOnClickListener(v -> finish());
        findViewById(R.id.edit_profile_avatar_frame).setOnClickListener(v -> pickImageLauncher.launch("image/*"));
        findViewById(R.id.edit_profile_pick_avatar).setOnClickListener(v -> pickImageLauncher.launch("image/*"));
        removeAvatarBtn.setOnClickListener(v -> {
            ProfileMetadataStore.clearAvatar(this);
            renderAvatar();
        });
        findViewById(R.id.edit_goal_60).setOnClickListener(v -> goalInput.setText("60"));
        findViewById(R.id.edit_goal_90).setOnClickListener(v -> goalInput.setText("90"));
        findViewById(R.id.edit_goal_120).setOnClickListener(v -> goalInput.setText("120"));
        findViewById(R.id.edit_goal_180).setOnClickListener(v -> goalInput.setText("180"));
        saveBtn.setOnClickListener(v -> saveChanges());

        populateForm();
    }

    // Đổ dữ liệu hiện tại của tài khoản (tên, trường, lớp, mục tiêu ngày, bio, avatar) lên các ô nhập.
    private void populateForm() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        if (user == null) {
            finish();
            return;
        }
        ProfileMetadataStore.Data meta = ProfileMetadataStore.load(this);
        nameInput.setText(user.effectiveName());
        schoolInput.setText(meta.schoolMajor);
        classInput.setText(meta.classYear);
        goalInput.setText(String.valueOf(meta.dailyGoalMinutes));
        bioInput.setText(meta.bio);
        renderAvatar();
    }

    // Hiển thị ảnh đại diện nếu đã chọn, ngược lại hiện chữ cái đầu của tên.
    private void renderAvatar() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        String name = user == null ? "S" : user.effectiveName();
        String initial = name.isEmpty() ? "S" : name.substring(0, 1).toUpperCase(Locale.getDefault());
        avatarInitial.setText(initial);

        ProfileMetadataStore.Data meta = ProfileMetadataStore.load(this);
        Bitmap bitmap = meta.avatarPath.isEmpty() ? null : BitmapFactory.decodeFile(meta.avatarPath);
        if (bitmap != null) {
            avatarImage.setImageBitmap(bitmap);
            avatarImage.setVisibility(View.VISIBLE);
            avatarInitial.setVisibility(View.GONE);
            removeAvatarBtn.setVisibility(View.VISIBLE);
        } else {
            avatarImage.setVisibility(View.GONE);
            avatarInitial.setVisibility(View.VISIBLE);
            removeAvatarBtn.setVisibility(View.GONE);
        }
    }

    // Kiểm tra dữ liệu, lưu hồ sơ cục bộ, cập nhật tên lên Firebase (nếu đổi tên) và đồng bộ Cloud.
    private void saveChanges() {
        AuthSession.User user = AuthSession.getCurrentUser(this);
        if (user == null) return;

        String newName = textOf(nameInput).trim();
        if (newName.isEmpty()) {
            Toast.makeText(this, R.string.auth_error_empty_name, Toast.LENGTH_SHORT).show();
            return;
        }
        int goalMinutes;
        try {
            goalMinutes = Integer.parseInt(textOf(goalInput).trim());
        } catch (NumberFormatException e) {
            Toast.makeText(this, R.string.profile_error_goal, Toast.LENGTH_SHORT).show();
            return;
        }
        if (goalMinutes < 10 || goalMinutes > 1440) {
            Toast.makeText(this, R.string.profile_error_goal, Toast.LENGTH_SHORT).show();
            return;
        }

        String school = textOf(schoolInput).trim();
        String classYear = textOf(classInput).trim();
        String bio = textOf(bioInput).trim();

        ProfileMetadataStore.save(this, school, classYear, bio, goalMinutes);

        boolean nameChanged = !newName.equals(user.displayName.trim());
        if (!nameChanged) {
            cloudSync.uploadQuietlyIfSignedIn(true);
            Toast.makeText(this, R.string.profile_name_updated, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setSaving(true);
        authClient.updateDisplayName(user, newName, new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User updated) {
                if (isFinishing() || isDestroyed()) return;
                setSaving(false);
                AuthSession.saveLogin(EditProfileActivity.this, updated);
                cloudSync.uploadQuietlyIfSignedIn(true);
                Toast.makeText(EditProfileActivity.this, R.string.profile_name_updated, Toast.LENGTH_SHORT).show();
                finish();
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                setSaving(false);
                Toast.makeText(EditProfileActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    // Bật/tắt vòng xoay loading khi đang gọi API đổi tên lên Firebase.
    private void setSaving(boolean busy) {
        saveBtn.setEnabled(!busy);
        saveBtn.setText(busy ? "" : getString(R.string.profile_save_name));
        loadingSpinner.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    // Lấy chuỗi an toàn từ ô TextInputEditText.
    private static String textOf(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }
}
