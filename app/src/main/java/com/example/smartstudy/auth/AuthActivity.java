package com.example.smartstudy.auth;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.main.MainActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Entry Login / Registration screen backed by Firebase Auth REST API via Volley + SharedPreferences.
 * Auto-skips to MainActivity when the user previously logged in with Remember Me checked.
 */
public class AuthActivity extends AppCompatActivity {
    public static final String EXTRA_FROM_MAIN = "auth.from_main";

    private FirebaseAuthVolleyClient authClient;
    private FirestoreCloudSync cloudSync;
    private boolean fromMain;
    private boolean registerMode;
    private boolean loading;

    private TextView heading;
    private TextView subheading;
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
        View root = findViewById(R.id.auth_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        authClient = new FirebaseAuthVolleyClient(this);
        cloudSync = new FirestoreCloudSync(this);
        heading = findViewById(R.id.auth_heading);
        subheading = findViewById(R.id.auth_subheading);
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

        if (savedInstanceState != null) {
            registerMode = savedInstanceState.getBoolean("auth.registerMode", false);
        }

        View backBtn = findViewById(R.id.auth_back);
        backBtn.setVisibility(fromMain ? View.VISIBLE : View.GONE);
        backBtn.setOnClickListener(v -> finish());

        findViewById(R.id.auth_guest_btn).setOnClickListener(v -> proceedToApp());
        findViewById(R.id.auth_switch_row).setOnClickListener(v -> setMode(!registerMode));
        forgotBtn.setOnClickListener(v -> openForgotPassword());
        submitBtn.setOnClickListener(v -> submit());

        renderMode();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("auth.registerMode", registerMode);
    }

    private void setMode(boolean register) {
        if (loading || registerMode == register) return;
        registerMode = register;
        hideError();
        renderMode();
    }

    private void renderMode() {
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
        FirebaseAuthVolleyClient.AuthCallback callback = new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User user) {
                if (isFinishing() || isDestroyed()) return;
                AuthSession.saveLogin(AuthActivity.this, user);
                cloudSync.syncOnLogin(user, (synced, syncMsg) -> {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    Toast.makeText(AuthActivity.this,
                            registerMode ? R.string.auth_register_success : R.string.auth_login_success,
                            Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    proceedToApp();
                });
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                setLoading(false);
                showError(message);
            }
        };

        if (registerMode) {
            authClient.signUp(name, email, password, remember, callback);
        } else {
            authClient.signIn(email, password, remember, callback);
        }
    }

    private void proceedToApp() {
        if (fromMain) {
            finish();
        } else {
            openMainAndFinish();
        }
    }

    private void openMainAndFinish() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private void openForgotPassword() {
        if (loading) return;
        startActivity(new Intent(this, ForgotPasswordActivity.class)
                .putExtra(ForgotPasswordActivity.EXTRA_EMAIL, textOf(emailInput).trim()));
    }

    private void setLoading(boolean busy) {
        loading = busy;
        submitBtn.setEnabled(!busy);
        forgotBtn.setEnabled(!busy);
        loadingIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        submitBtn.setText(busy ? "" : getString(
                registerMode ? R.string.auth_action_register : R.string.auth_action_login));
    }

    private void showError(String message) {
        errorBanner.setText(message);
        errorBanner.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        errorBanner.setVisibility(View.GONE);
    }

    private static String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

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
