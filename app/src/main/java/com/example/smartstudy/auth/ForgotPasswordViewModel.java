package com.example.smartstudy.auth;

import android.app.Application;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import com.example.smartstudy.R;

/** Retains an in-flight reset across rotation without retaining the Activity. */
public class ForgotPasswordViewModel extends AndroidViewModel {
    static final class State {
        final boolean loading;
        final boolean sent;
        final String error;

        State(boolean loading, boolean sent, String error) {
            this.loading = loading;
            this.sent = sent;
            this.error = error;
        }
    }

    private final SavedStateHandle savedState;
    private final FirebaseAuthVolleyClient client;
    private final MutableLiveData<State> state;

    public ForgotPasswordViewModel(Application application, SavedStateHandle savedState) {
        super(application);
        this.savedState = savedState;
        client = new FirebaseAuthVolleyClient(application);
        // A request lost to process death can be retried, but is never resent automatically.
        state = new MutableLiveData<>(new State(false,
                Boolean.TRUE.equals(savedState.get("reset.sent")), null));
    }

    LiveData<State> state() { return state; }

    String email() {
        String value = savedState.get("reset.email");
        return value == null ? "" : value;
    }

    void initializeEmail(String email) {
        if (!savedState.contains("reset.email")) setEmail(email == null ? "" : email);
    }

    void setEmail(String email) { savedState.set("reset.email", email); }

    void editEmail() {
        if (state.getValue().loading) return;
        savedState.set("reset.sent", false);
        state.setValue(new State(false, false, null));
    }

    void send() {
        State current = state.getValue();
        if (current.loading || current.sent) return;
        String target = email().trim();
        AuthValidator.Error error = AuthValidator.validateEmail(target);
        if (error != AuthValidator.Error.NONE) {
            state.setValue(new State(false, false, getApplication().getString(
                    error == AuthValidator.Error.EMPTY_EMAIL
                            ? R.string.auth_error_empty_email : R.string.auth_error_invalid_email)));
            return;
        }
        setEmail(target);
        state.setValue(new State(true, false, null));
        client.sendPasswordReset(target, new FirebaseAuthVolleyClient.SimpleCallback() {
            @Override public void onSuccess() {
                savedState.set("reset.sent", true);
                state.setValue(new State(false, true, null));
            }

            @Override public void onError(String message) {
                state.setValue(new State(false, false, message));
            }
        });
    }
}
