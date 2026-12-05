package com.medora.app.auth;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;

import java.util.HashSet;
import java.util.Set;

/** Firebase email/password account operations and listener deduplication. */
public final class FirebaseAuthRepository {
    public interface Callback { void complete(boolean success, String message); }

    @Nullable private final FirebaseAuth auth;
    private final Set<FirebaseAuth.AuthStateListener> registeredListeners = new HashSet<>();

    public FirebaseAuthRepository(Context context) {
        FirebaseAuth initialized = null;
        try {
            FirebaseApp app = FirebaseApp.initializeApp(context.getApplicationContext());
            if (app != null) initialized = FirebaseAuth.getInstance(app);
        } catch (RuntimeException ignored) {
            // Handled via isConfigured() so missing Firebase config surfaces cleanly in UI.
        }
        auth = initialized;
    }

    public boolean isConfigured() { return auth != null; }

    @Nullable public FirebaseUser currentUser() { return auth == null ? null : auth.getCurrentUser(); }

    public synchronized void addAuthStateListener(FirebaseAuth.AuthStateListener listener) {
        if (auth == null || listener == null || registeredListeners.contains(listener)) return;
        registeredListeners.add(listener);
        auth.addAuthStateListener(listener);
    }

    public synchronized void removeAuthStateListener(FirebaseAuth.AuthStateListener listener) {
        if (auth == null || listener == null || !registeredListeners.remove(listener)) return;
        auth.removeAuthStateListener(listener);
    }

    public void createAccount(String email, String password, Callback callback) {
        createAccount(email, password, null, callback);
    }

    public void createAccount(String email, String password, @Nullable String displayName, Callback callback) {
        if (auth == null) {
            callback.complete(false, "Firebase is not configured for this app yet.");
            return;
        }
        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (task.isCanceled()) {
                callback.complete(false, "Account creation was canceled. Please try again.");
                return;
            }
            if (!task.isSuccessful()) {
                callback.complete(false, messageFor(task.getException()));
                return;
            }
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) {
                callback.complete(false, "The account was created, but MEDORA could not load it. Sign in again.");
                return;
            }
            String trimmedName = displayName == null ? "" : displayName.trim();
            if (!trimmedName.isEmpty()) {
                UserProfileChangeRequest profile = new UserProfileChangeRequest.Builder()
                        .setDisplayName(trimmedName)
                        .build();
                user.updateProfile(profile).addOnCompleteListener(ignored -> sendInitialVerification(user, callback));
            } else {
                sendInitialVerification(user, callback);
            }
        });
    }

    private void sendInitialVerification(FirebaseUser user, Callback callback) {
        user.sendEmailVerification().addOnCompleteListener(verification -> {
            if (verification.isSuccessful()) {
                callback.complete(true, "Account created. Open the verification email before using cloud features.");
            } else {
                callback.complete(true, "Account created, but the verification email could not be sent. Use Resend verification from Profile → Firebase account.");
            }
        });
    }

    public void signIn(String email, String password, Callback callback) {
        if (auth == null) {
            callback.complete(false, "Firebase is not configured for this app yet.");
            return;
        }
        auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (task.isCanceled()) {
                callback.complete(false, "Sign-in was canceled. Please try again.");
                return;
            }
            if (!task.isSuccessful()) {
                callback.complete(false, messageFor(task.getException()));
                return;
            }
            FirebaseUser user = auth.getCurrentUser();
            callback.complete(user != null, user == null
                    ? "Sign-in succeeded, but the account could not be loaded. Try again."
                    : user.isEmailVerified()
                    ? "You are signed in."
                    : "You are signed in, but your email is not verified. Verify it before using cloud features.");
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
        auth.sendPasswordResetEmail(email).addOnCompleteListener(task -> {
            if (task.isCanceled()) {
                callback.complete(false, "Password reset request was canceled. Try again.");
                return;
            }
            callback.complete(task.isSuccessful(),
                    task.isSuccessful()
                            ? "Password reset email sent to " + email + ". Check your inbox and spam folder."
                            : messageFor(task.getException()));
        });
    }

    public void refreshVerification(Callback callback) {
        FirebaseUser user = currentUser();
        if (user == null) { callback.complete(false, "You are signed out."); return; }
        user.reload().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) { callback.complete(false, messageFor(task.getException())); return; }
            FirebaseUser refreshed = currentUser();
            if (refreshed != null && refreshed.isEmailVerified()) {
                // Force-refresh ID token so Firestore security rules immediately see email_verified == true.
                refreshed.getIdToken(true).addOnCompleteListener(ignored ->
                        callback.complete(true, "Your email is verified."));
            } else {
                callback.complete(false,
                        "MEDORA has not received verification yet. Open the email link, then check again.");
            }
        });
    }

    public void signOut() { if (auth != null) auth.signOut(); }

    private static String messageFor(@Nullable Exception error) {
        if (error instanceof FirebaseNetworkException) {
            return "Could not reach Firebase. Check your internet connection and try again.";
        }
        if (error instanceof FirebaseTooManyRequestsException) {
            return "Too many attempts. Wait a little and try again.";
        }
        String code = error instanceof FirebaseAuthException
                ? ((FirebaseAuthException) error).getErrorCode() : "";
        switch (code) {
            case "ERROR_INVALID_EMAIL": return "Enter a valid email address.";
            case "ERROR_EMAIL_ALREADY_IN_USE": return "An account already uses this email. Try signing in.";
            case "ERROR_WEAK_PASSWORD": return "Choose a stronger password with at least 6 characters.";
            case "ERROR_USER_DISABLED": return "This account has been disabled. Contact support for help.";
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
