package com.example.smartstudy.auth;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class ForgotPasswordActivity extends AppCompatActivity {
    public static final String EXTRA_EMAIL = "reset.initial_email";
    public static final String EXTRA_FROM_PROFILE = "reset.from_profile";

    // Khởi tạo màn hình Quên/Đổi mật khẩu, gắn ViewModel và lắng nghe LiveData để tự cập nhật giao diện.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_forgot_password);
        View root = findViewById(R.id.forgot_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);

        ForgotPasswordViewModel model = new ViewModelProvider(this)
                .get(ForgotPasswordViewModel.class);
        model.initializeEmail(getIntent().getStringExtra(EXTRA_EMAIL));
        TextInputEditText email = findViewById(R.id.forgot_email_input);
        email.setText(model.email());
        email.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                model.setEmail(s.toString());
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        email.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            model.send();
            return true;
        });
        findViewById(R.id.forgot_back).setOnClickListener(v -> finish());
        findViewById(R.id.forgot_login_btn).setOnClickListener(v -> finish());
        boolean fromProfile = getIntent().getBooleanExtra(EXTRA_FROM_PROFILE, false);
        if (fromProfile) {
            ((TextView) findViewById(R.id.forgot_login_btn)).setText(R.string.account_back);
            ((TextView) findViewById(R.id.forgot_help)).setText(R.string.account_password_next_login);
        }
        findViewById(R.id.forgot_edit_btn).setOnClickListener(v -> model.editEmail());
        MaterialButton send = findViewById(R.id.forgot_send_btn);
        send.setOnClickListener(v -> model.send());
        TextView error = findViewById(R.id.forgot_error_text);
        TextView title = findViewById(R.id.forgot_heading);
        TextView message = findViewById(R.id.forgot_message);
        ImageView icon = findViewById(R.id.forgot_icon);
        model.state().observe(this, state -> {
            findViewById(R.id.forgot_form).setVisibility(state.sent ? View.GONE : View.VISIBLE);
            findViewById(R.id.forgot_success).setVisibility(state.sent ? View.VISIBLE : View.GONE);
            findViewById(R.id.forgot_loading).setVisibility(state.loading ? View.VISIBLE : View.GONE);
            email.setEnabled(!state.loading);
            send.setEnabled(!state.loading);
            send.setText(state.loading ? R.string.forgot_sending : R.string.auth_reset_send);
            error.setText(state.error);
            error.setVisibility(state.error == null ? View.GONE : View.VISIBLE);
            title.setText(state.sent ? R.string.forgot_success_title
                    : fromProfile ? R.string.account_password : R.string.auth_reset_title);
            message.setText(state.sent ? R.string.forgot_success_message : R.string.auth_reset_message);
            icon.setImageResource(state.sent ? R.drawable.ic_profile_check : R.drawable.ic_lock_reset);
            ((TextView) findViewById(R.id.forgot_sent_email)).setText(model.email().trim());
            if (state.loading || state.sent) {
                new WindowInsetsControllerCompat(getWindow(), root)
                        .hide(WindowInsetsCompat.Type.ime());
                email.clearFocus();
            }
        });
    }
}
