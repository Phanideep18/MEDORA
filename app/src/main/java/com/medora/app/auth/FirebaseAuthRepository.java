package com.medora.app.auth;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/** Firebase email/password account operations. Local medication use does not depend on sign-in. */
public final class FirebaseAuthRepository {
    public interface Callback { void complete(boolean success, String message); }

    @Nullable private final FirebaseAuth auth;

    public FirebaseAuthRepository(Context context) {
        FirebaseAuth initialized = null;
        try {
            FirebaseApp app = FirebaseApp.initializeApp(context.getApplicationContext());
            if (app != null) initialized = FirebaseAuth.getInstance(app);
        } catch (RuntimeException ignored) {
            // A missing Firebase project configuration must not prevent local MEDORA use.
        }
        auth = initialized;
    }

    public boolean isConfigured() { return auth != null; }
    @Nullable public FirebaseUser currentUser() { return auth == null ? null : auth.getCurrentUser(); }

    public void createAccount(String email, String password, Callback callback) {
        if (auth == null) { callback.complete(false, "Firebase is not configured for this app yet."); return; }
        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) { callback.complete(false, messageFor(task.getException())); return; }
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) { callback.complete(false, "The account was created, but MEDORA could not load it. Sign in again."); return; }
            user.sendEmailVerification().addOnCompleteListener(verification -> {
                if (verification.isSuccessful()) {
                    callback.complete(true, "Account created. Open the verification email before using cloud features.");
                } else {
                    callback.complete(true, "Account created, but the verification email could not be sent. Use Resend verification from this screen.");
                }
            });
        });
    }

    public void signIn(String email, String password, Callback callback) {
        if (auth == null) { callback.complete(false, "Firebase is not configured for this app yet."); return; }
        auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) { callback.complete(false, messageFor(task.getException())); return; }
            FirebaseUser user = auth.getCurrentUser();
            callback.complete(user != null, user == null ? "Sign-in succeeded, but the account could not be loaded. Try again." :
                    user.isEmailVerified() ? "You are signed in. Your local medicines remain on this device." :
                            "You are signed in, but your email is not verified. Verify it before using cloud features.");
        });
    }

    public void resendVerification(Callback callback) {
        FirebaseUser user = currentUser();
        if (user == null) { callback.complete(false, "Sign in first to resend the verification email."); return; }
        if (user.isEmailVerified()) { callback.complete(true, "This email is already verified."); return; }
        user.sendEmailVerification().addOnCompleteListener(task -> callback.complete(task.isSuccessful(),
                task.isSuccessful() ? "Verification email sent. Check your inbox and spam folder." : messageFor(task.getException())));
    }

    public void sendPasswordReset(String email, Callback callback) {
        if (auth == null) { callback.complete(false, "Firebase is not configured for this app yet."); return; }
        auth.sendPasswordResetEmail(email).addOnCompleteListener(task -> callback.complete(task.isSuccessful(),
                task.isSuccessful() ? "Password reset email sent. Check your inbox and spam folder." : messageFor(task.getException())));
    }

    public void refreshVerification(Callback callback) {
        FirebaseUser user = currentUser();
        if (user == null) { callback.complete(false, "You are signed out."); return; }
        user.reload().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) { callback.complete(false, messageFor(task.getException())); return; }
            FirebaseUser refreshed = currentUser();
            callback.complete(refreshed != null && refreshed.isEmailVerified(),
                    refreshed != null && refreshed.isEmailVerified() ? "Your email is verified." :
                            "MEDORA has not received verification yet. Open the email link, then check again.");
        });
    }

    public void signOut() { if (auth != null) auth.signOut(); }

    private static String messageFor(@Nullable Exception error) {
        String code = error instanceof com.google.firebase.auth.FirebaseAuthException
                ? ((com.google.firebase.auth.FirebaseAuthException) error).getErrorCode() : "";
        switch (code) {
            case "ERROR_INVALID_EMAIL": return "Enter a valid email address.";
            case "ERROR_EMAIL_ALREADY_IN_USE": return "An account already uses this email. Try signing in.";
            case "ERROR_WEAK_PASSWORD": return "Choose a stronger password with at least 6 characters.";
            case "ERROR_USER_NOT_FOUND":
            case "ERROR_WRONG_PASSWORD":
            case "ERROR_INVALID_CREDENTIAL": return "Email or password is incorrect.";
            case "ERROR_TOO_MANY_REQUESTS": return "Too many attempts. Wait a little and try again.";
            case "ERROR_NETWORK_REQUEST_FAILED": return "Could not reach Firebase. Check your internet connection and try again.";
            case "ERROR_OPERATION_NOT_ALLOWED": return "Email and password sign-in is not enabled in the Firebase project.";
            default: return "MEDORA could not complete that request. Check your connection and Firebase Auth settings, then try again.";
        }
    }
}
