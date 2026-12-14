package com.example.smartstudy.auth;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.main.MainActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Entry Login / Registration screen backed by Firebase Auth REST API via Volley + SharedPreferences.
 * Enforces strict email verification before saving a session or entering MainActivity.
 */
public class AuthActivity extends AppCompatActivity {
    public static final String EXTRA_FROM_MAIN = "auth.from_main";
    private static final long RESEND_COOLDOWN_MS = 30_000L;

    private FirebaseAuthVolleyClient authClient;
    private FirestoreCloudSync cloudSync;
    private boolean fromMain;
    private boolean registerMode;
    private boolean loading;

    private AuthSession.User pendingUser;
    private boolean pendingFromRegister;
    private boolean verifyBusy;
    private CountDownTimer resendTimer;
    private int resendCooldownSec;

    private View rootView;
    private TextView heading;
    private TextView subheading;
    private View formPanel;
    private TextInputLayout nameLayout;
    private TextInputLayout confirmLayout;
    private TextInputEditText nameInput;
    private TextInputEditText emailInput;
    private TextInputEditText passwordInput;
    private TextInputEditText confirmInput;
    private CheckBox rememberCheck;
    private MaterialButton forgotBtn;
    private TextView errorBanner;
    private MaterialButton submitBtn;
    private View loadingIndicator;
    private TextView switchPrompt;
    private TextView switchAction;

    private View verifyPanel;
    private TextView verifyDesc;
    private TextView verifyEmailView;
    private TextView verifyStatusView;
    private MaterialButton verifyCheckBtn;
    private View verifyLoadingIndicator;
    private MaterialButton verifyResendBtn;
    private MaterialButton verifyChangeEmailBtn;

    // Khởi tạo màn hình Đăng nhập/Đăng ký; tự chuyển thẳng vào MainActivity nếu đã Ghi nhớ đăng nhập.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fromMain = getIntent().getBooleanExtra(EXTRA_FROM_MAIN, false);
        if (!fromMain && AuthSession.isLoggedIn(this)) {
            openMainAndFinish();
            return;
        }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_auth);
        rootView = findViewById(R.id.auth_root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        authClient = new FirebaseAuthVolleyClient(this);
        cloudSync = new FirestoreCloudSync(this);
        heading = findViewById(R.id.auth_heading);
        subheading = findViewById(R.id.auth_subheading);
        formPanel = findViewById(R.id.auth_form_panel);
        nameLayout = findViewById(R.id.auth_name_layout);
        confirmLayout = findViewById(R.id.auth_confirm_layout);
        nameInput = findViewById(R.id.auth_name_input);
        emailInput = findViewById(R.id.auth_email_input);
        passwordInput = findViewById(R.id.auth_password_input);
        confirmInput = findViewById(R.id.auth_confirm_input);
        rememberCheck = findViewById(R.id.auth_remember_me);
        forgotBtn = findViewById(R.id.auth_forgot_btn);
        errorBanner = findViewById(R.id.auth_error_banner);
        submitBtn = findViewById(R.id.auth_submit_btn);
        loadingIndicator = findViewById(R.id.auth_loading);
        switchPrompt = findViewById(R.id.auth_switch_prompt);
        switchAction = findViewById(R.id.auth_switch_action);

        verifyPanel = findViewById(R.id.auth_verify_panel);
        verifyDesc = findViewById(R.id.auth_verify_desc);
        verifyEmailView = findViewById(R.id.auth_verify_email);
        verifyStatusView = findViewById(R.id.auth_verify_status);
        verifyCheckBtn = findViewById(R.id.auth_verify_check_btn);
        verifyLoadingIndicator = findViewById(R.id.auth_verify_loading);
        verifyResendBtn = findViewById(R.id.auth_verify_resend_btn);
        verifyChangeEmailBtn = findViewById(R.id.auth_verify_change_email_btn);

        if (savedInstanceState != null) {
            registerMode = savedInstanceState.getBoolean("auth.registerMode", false);
            pendingFromRegister = savedInstanceState.getBoolean("auth.pendingFromRegister", false);
            String pendingUid = savedInstanceState.getString("auth.pendingUid", "");
            if (!pendingUid.isEmpty()) {
                pendingUser = new AuthSession.User(
                        pendingUid,
                        savedInstanceState.getString("auth.pendingEmail", ""),
                        savedInstanceState.getString("auth.pendingName", ""),
                        savedInstanceState.getString("auth.pendingIdToken", ""),
                        savedInstanceState.getString("auth.pendingRefreshToken", ""),
                        savedInstanceState.getLong("auth.pendingExpiresAt", 0L),
                        savedInstanceState.getBoolean("auth.pendingRemember", true));
            }
        }

        View backBtn = findViewById(R.id.auth_back);
        backBtn.setVisibility(fromMain ? View.VISIBLE : View.GONE);
        backBtn.setOnClickListener(v -> finish());

        findViewById(R.id.auth_guest_btn).setOnClickListener(v -> proceedToApp());
        findViewById(R.id.auth_switch_row).setOnClickListener(v -> setMode(!registerMode));
        forgotBtn.setOnClickListener(v -> openForgotPassword());
        submitBtn.setOnClickListener(v -> submit());

        verifyCheckBtn.setOnClickListener(v -> verifyAndContinue());
        verifyResendBtn.setOnClickListener(v -> resendVerificationEmail());
        verifyChangeEmailBtn.setOnClickListener(v -> exitVerificationMode());

        renderMode();
    }

    // Lưu trạng thái chế độ đăng ký và tài khoản đang chờ xác minh email khi xoay màn hình.
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("auth.registerMode", registerMode);
        outState.putBoolean("auth.pendingFromRegister", pendingFromRegister);
        if (pendingUser != null) {
            outState.putString("auth.pendingUid", pendingUser.uid);
            outState.putString("auth.pendingEmail", pendingUser.email);
            outState.putString("auth.pendingName", pendingUser.displayName);
            outState.putString("auth.pendingIdToken", pendingUser.idToken);
            outState.putString("auth.pendingRefreshToken", pendingUser.refreshToken);
            outState.putLong("auth.pendingExpiresAt", pendingUser.expiresAtMs);
            outState.putBoolean("auth.pendingRemember", pendingUser.remembered);
        }
    }

    // Hủy bộ đếm ngược gửi lại email khi đóng màn hình để tránh rò rỉ bộ nhớ.
    @Override
    protected void onDestroy() {
        cancelResendTimer();
        super.onDestroy();
    }

    // Chuyển đổi qua lại giữa chế độ Đăng nhập và Đăng ký.
    private void setMode(boolean register) {
        if (loading || registerMode == register) return;
        registerMode = register;
        hideError();
        renderMode();
    }

    // Cập nhật giao diện giữa 3 trạng thái: Form Đăng nhập, Form Đăng ký, hoặc Bảng chờ xác minh email.
    private void renderMode() {
        if (pendingUser != null) {
            formPanel.setVisibility(View.GONE);
            verifyPanel.setVisibility(View.VISIBLE);
            heading.setText(R.string.auth_verify_title);
            subheading.setText(R.string.auth_verify_subtitle);
            verifyDesc.setText(pendingFromRegister
                    ? R.string.auth_verify_desc_register
                    : R.string.auth_verify_desc_login);
            verifyEmailView.setText(pendingUser.email);
            updateResendButtonState();
            return;
        }

        verifyPanel.setVisibility(View.GONE);
        formPanel.setVisibility(View.VISIBLE);
        heading.setText(registerMode ? R.string.auth_title_register : R.string.auth_title_login);
        subheading.setText(registerMode ? R.string.auth_subtitle_register : R.string.auth_subtitle_login);
        nameLayout.setVisibility(registerMode ? View.VISIBLE : View.GONE);
        confirmLayout.setVisibility(registerMode ? View.VISIBLE : View.GONE);
        forgotBtn.setVisibility(registerMode ? View.GONE : View.VISIBLE);
        switchPrompt.setText(registerMode ? R.string.auth_has_account_prompt : R.string.auth_no_account_prompt);
        switchAction.setText(registerMode ? R.string.auth_tab_login : R.string.auth_tab_register);
        submitBtn.setText(loading ? "" : getString(
                registerMode ? R.string.auth_action_register : R.string.auth_action_login));
    }

    // Xử lý bấm nút Đăng nhập / Tạo tài khoản: kiểm tra form, gọi Firebase Auth và kiểm tra xác minh email.
    private void submit() {
        if (loading) return;
        hideError();
        String name = textOf(nameInput);
        String email = textOf(emailInput);
        String password = textOf(passwordInput);
        String confirm = textOf(confirmInput);
        boolean remember = rememberCheck.isChecked();

        AuthValidator.Error error = registerMode
                ? AuthValidator.validateRegister(name, email, password, confirm)
                : AuthValidator.validateLogin(email, password);
        if (error != AuthValidator.Error.NONE) {
            showError(getString(validationErrorRes(error)));
            return;
        }

        setLoading(true);
        if (registerMode) {
            authClient.signUp(name, email, password, remember, new FirebaseAuthVolleyClient.AuthCallback() {
                @Override
                public void onSuccess(AuthSession.User user) {
                    if (isFinishing() || isDestroyed()) return;
                    // Send verification email right away; do not save login until verified.
                    authClient.sendEmailVerification(user.idToken, new FirebaseAuthVolleyClient.SimpleCallback() {
                        @Override
                        public void onSuccess() {
                            if (isFinishing() || isDestroyed()) return;
                            setLoading(false);
                            enterVerificationMode(user, true,
                                    getString(R.string.auth_verify_sent_initial), false, true);
                        }

                        @Override
                        public void onError(String message) {
                            if (isFinishing() || isDestroyed()) return;
                            setLoading(false);
                            enterVerificationMode(user, true, message, true, false);
                        }
                    });
                }

                @Override
                public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    showError(message);
                }
            });
        } else {
            authClient.signIn(email, password, remember, new FirebaseAuthVolleyClient.AuthCallback() {
                @Override
                public void onSuccess(AuthSession.User user) {
                    if (isFinishing() || isDestroyed()) return;
                    authClient.checkEmailVerified(user.idToken, new FirebaseAuthVolleyClient.VerificationCallback() {
                        @Override
                        public void onResult(boolean emailVerified) {
                            if (isFinishing() || isDestroyed()) return;
                            if (emailVerified) {
                                completeVerifiedLogin(user, false);
                            } else {
                                setLoading(false);
                                enterVerificationMode(user, false, null, false, false);
                            }
                        }

                        @Override
                        public void onError(String message) {
                            if (isFinishing() || isDestroyed()) return;
                            setLoading(false);
                            showError(message);
                        }
                    });
                }

                @Override
                public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    showError(message);
                }
            });
        }
    }

    // Chuyển sang giao diện chờ xác minh email (hiển thị địa chỉ email vừa nhập để người dùng kiểm tra).
    private void enterVerificationMode(AuthSession.User user, boolean fromRegister,
                                       String statusMessage, boolean isError, boolean startCooldown) {
        pendingUser = user;
        pendingFromRegister = fromRegister;
        hideKeyboard();
        hideError();
        if (statusMessage != null && !statusMessage.isEmpty()) {
            showVerifyStatus(statusMessage, isError);
        } else {
            verifyStatusView.setVisibility(View.GONE);
        }
        if (startCooldown) {
            startResendCooldown();
        } else {
            cancelResendTimer();
        }
        renderMode();
    }

    // Thoát màn hình chờ xác minh để người dùng quay lại sửa email nếu nhập nhầm.
    private void exitVerificationMode() {
        if (verifyBusy) return;
        cancelResendTimer();
        pendingUser = null;
        verifyStatusView.setVisibility(View.GONE);
        renderMode();
        emailInput.requestFocus();
        if (emailInput.getText() != null) {
            emailInput.setSelection(emailInput.getText().length());
        }
    }

    // Kiểm tra lại với Firebase xem email đã xác minh chưa; nếu rồi thì làm mới token và cho vào app.
    private void verifyAndContinue() {
        if (pendingUser == null || verifyBusy) return;
        setVerifyBusy(true);
        verifyStatusView.setVisibility(View.GONE);
        final AuthSession.User candidate = pendingUser;
        authClient.checkEmailVerified(candidate.idToken, new FirebaseAuthVolleyClient.VerificationCallback() {
            @Override
            public void onResult(boolean emailVerified) {
                if (isFinishing() || isDestroyed()) return;
                if (!emailVerified) {
                    setVerifyBusy(false);
                    showVerifyStatus(getString(R.string.auth_verify_not_yet), true);
                    return;
                }
                // Refresh ID token so the verified claim is updated before Firestore sync.
                authClient.refreshIdToken(candidate, new FirebaseAuthVolleyClient.AuthCallback() {
                    @Override
                    public void onSuccess(AuthSession.User refreshed) {
                        if (isFinishing() || isDestroyed()) return;
                        completeVerifiedLogin(refreshed, pendingFromRegister);
                    }

                    @Override
                    public void onError(String ignored) {
                        if (isFinishing() || isDestroyed()) return;
                        completeVerifiedLogin(candidate, pendingFromRegister);
                    }
                });
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                setVerifyBusy(false);
                showVerifyStatus(message, true);
            }
        });
    }

    // Gửi lại liên kết xác minh tới hộp thư Gmail và kích hoạt đếm ngược 30 giây.
    private void resendVerificationEmail() {
        if (pendingUser == null || verifyBusy || resendCooldownSec > 0) return;
        setVerifyBusy(true);
        verifyStatusView.setVisibility(View.GONE);
        authClient.sendEmailVerification(pendingUser.idToken, new FirebaseAuthVolleyClient.SimpleCallback() {
            @Override
            public void onSuccess() {
                if (isFinishing() || isDestroyed()) return;
                setVerifyBusy(false);
                showVerifyStatus(getString(R.string.auth_verify_sent_ok), false);
                startResendCooldown();
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                setVerifyBusy(false);
                showVerifyStatus(message, true);
            }
        });
    }

    // Lưu phiên đăng nhập sau khi đã xác minh email, đồng bộ dữ liệu Cloud rồi chuyển vào MainActivity.
    private void completeVerifiedLogin(AuthSession.User user, boolean fromRegister) {
        AuthSession.saveLogin(this, user);
        cloudSync.syncOnLogin(user, (synced, syncMsg) -> {
            if (isFinishing() || isDestroyed()) return;
            setLoading(false);
            setVerifyBusy(false);
            cancelResendTimer();
            Toast.makeText(AuthActivity.this,
                    fromRegister ? R.string.auth_register_success : R.string.auth_login_success,
                    Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            proceedToApp();
        });
    }

    // Bắt đầu đếm ngược 30 giây cho nút "Gửi lại email xác minh" tránh bị Firebase chặn spam.
    private void startResendCooldown() {
        cancelResendTimer();
        resendCooldownSec = (int) (RESEND_COOLDOWN_MS / 1000L);
        updateResendButtonState();
        resendTimer = new CountDownTimer(RESEND_COOLDOWN_MS, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                resendCooldownSec = Math.max(1, (int) ((millisUntilFinished + 999L) / 1000L));
                updateResendButtonState();
            }

            @Override
            public void onFinish() {
                resendCooldownSec = 0;
                resendTimer = null;
                updateResendButtonState();
            }
        }.start();
    }

    // Dừng và xóa bộ đếm ngược gửi lại email.
    private void cancelResendTimer() {
        if (resendTimer != null) {
            resendTimer.cancel();
            resendTimer = null;
        }
        resendCooldownSec = 0;
        if (verifyResendBtn != null) {
            updateResendButtonState();
        }
    }

    // Cập nhật chữ và trạng thái bật/tắt của nút Gửi lại theo số giây đếm ngược còn lại.
    private void updateResendButtonState() {
        boolean canResend = !verifyBusy && resendCooldownSec <= 0;
        verifyResendBtn.setEnabled(canResend);
        verifyResendBtn.setAlpha(canResend ? 1f : 0.6f);
        verifyResendBtn.setText(resendCooldownSec > 0
                ? getString(R.string.auth_verify_resend_wait, resendCooldownSec)
                : getString(R.string.auth_verify_resend_btn));
    }

    // Bật/tắt vòng xoay loading trên nút xác minh.
    private void setVerifyBusy(boolean busy) {
        verifyBusy = busy;
        verifyCheckBtn.setEnabled(!busy);
        verifyChangeEmailBtn.setEnabled(!busy);
        verifyLoadingIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        verifyCheckBtn.setText(busy ? "" : getString(R.string.auth_verify_check_btn));
        updateResendButtonState();
    }

    // Hiển thị thông báo trạng thái (đỏ khi lỗi, xanh khi thành công) trong khung xác minh email.
    private void showVerifyStatus(String message, boolean isError) {
        verifyStatusView.setText(message);
        verifyStatusView.setBackgroundColor(Color.parseColor(isError ? "#FFF1F1" : "#ECFDF3"));
        verifyStatusView.setTextColor(Color.parseColor(isError ? "#C93232" : "#15803D"));
        verifyStatusView.setVisibility(View.VISIBLE);
    }

    // Ẩn bàn phím ảo trên màn hình.
    private void hideKeyboard() {
        if (rootView != null) {
            new WindowInsetsControllerCompat(getWindow(), rootView)
                    .hide(WindowInsetsCompat.Type.ime());
        }
    }

    // Đóng màn hình nếu mở từ MainActivity (chế độ Khách), ngược lại mở mới MainActivity.
    private void proceedToApp() {
        if (fromMain) {
            finish();
        } else {
            openMainAndFinish();
        }
    }

    // Mở MainActivity và kết thúc AuthActivity để bấm Back không quay lại màn hình đăng nhập.
    private void openMainAndFinish() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    // Mở màn hình Quên mật khẩu và truyền sẵn email người dùng đang nhập dở.
    private void openForgotPassword() {
        if (loading) return;
        startActivity(new Intent(this, ForgotPasswordActivity.class)
                .putExtra(ForgotPasswordActivity.EXTRA_EMAIL, textOf(emailInput).trim()));
    }

    // Bật/tắt vòng xoay loading khi đang gọi API Đăng nhập / Đăng ký.
    private void setLoading(boolean busy) {
        loading = busy;
        submitBtn.setEnabled(!busy);
        forgotBtn.setEnabled(!busy);
        loadingIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        submitBtn.setText(busy ? "" : getString(
                registerMode ? R.string.auth_action_register : R.string.auth_action_login));
    }

    // Hiển thị thanh báo lỗi màu đỏ trên form.
    private void showError(String message) {
        errorBanner.setText(message);
        errorBanner.setVisibility(View.VISIBLE);
    }

    // Ẩn thanh báo lỗi.
    private void hideError() {
        errorBanner.setVisibility(View.GONE);
    }

    // Đọc chuỗi an toàn từ ô nhập liệu (tránh NullPointerException).
    private static String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    // Ánh xạ mã lỗi kiểm tra form (AuthValidator.Error) sang chuỗi tiếng Việt trong strings.xml.
    private static int validationErrorRes(AuthValidator.Error error) {
        switch (error) {
            case EMPTY_NAME: return R.string.auth_error_empty_name;
            case EMPTY_EMAIL: return R.string.auth_error_empty_email;
            case INVALID_EMAIL: return R.string.auth_error_invalid_email;
            case EMPTY_PASSWORD: return R.string.auth_error_empty_password;
            case PASSWORD_TOO_SHORT: return R.string.auth_error_short_password;
            case PASSWORD_MISMATCH: return R.string.auth_error_password_mismatch;
            default: return R.string.auth_error_invalid_email;
        }
    }
}
