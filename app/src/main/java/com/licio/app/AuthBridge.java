package com.licio.app;

import android.os.CancellationSignal;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import androidx.activity.ComponentActivity;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

/** يربط صفحة التطبيق بخدمة Firebase Authentication */
public class AuthBridge {
    private static final String NOT_LINKED = "التطبيق غير مربوط بالخادم بعد (google-services.json)";

    private final ComponentActivity activity;
    private final WebView webView;
    private String verificationId;

    AuthBridge(ComponentActivity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    private FirebaseAuth auth() {
        if (FirebaseApp.getApps(activity).isEmpty()) return null;
        FirebaseAuth auth = FirebaseAuth.getInstance();
        auth.setLanguageCode("ar");
        return auth;
    }

    @JavascriptInterface public boolean isSignedIn() {
        FirebaseAuth auth = auth();
        return auth != null && auth.getCurrentUser() != null;
    }

    @JavascriptInterface public void signOut() {
        FirebaseAuth auth = auth();
        if (auth != null) auth.signOut();
    }

    @JavascriptInterface public void sendCode(String phone) {
        activity.runOnUiThread(() -> {
            FirebaseAuth auth = auth();
            if (auth == null) { error(NOT_LINKED); return; }
            verificationId = null;
            PhoneAuthProvider.verifyPhoneNumber(PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(phone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    @Override public void onVerificationCompleted(PhoneAuthCredential credential) {
                        signIn(auth, credential);
                    }
                    @Override public void onVerificationFailed(FirebaseException e) {
                        error("تعذر إرسال الرمز: " + e.getLocalizedMessage());
                    }
                    @Override public void onCodeSent(String id, PhoneAuthProvider.ForceResendingToken token) {
                        verificationId = id;
                        call("onCodeSent", "");
                    }
                })
                .build());
        });
    }

    @JavascriptInterface public void verifyCode(String code) {
        activity.runOnUiThread(() -> {
            FirebaseAuth auth = auth();
            if (auth == null) { error(NOT_LINKED); return; }
            if (verificationId == null) { error("اطلب رمزاً جديداً"); return; }
            signIn(auth, PhoneAuthProvider.getCredential(verificationId, code));
        });
    }

    @JavascriptInterface public void google() {
        activity.runOnUiThread(() -> {
            FirebaseAuth auth = auth();
            int id = activity.getResources().getIdentifier("default_web_client_id", "string", activity.getPackageName());
            if (auth == null || id == 0) { error(NOT_LINKED); return; }
            GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(new GetSignInWithGoogleOption.Builder(activity.getString(id)).build())
                .build();
            CredentialManager.create(activity).getCredentialAsync(activity, request, new CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override public void onResult(GetCredentialResponse response) {
                        Credential c = response.getCredential();
                        if (c instanceof CustomCredential
                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                            String token = GoogleIdTokenCredential.createFrom(((CustomCredential) c).getData()).getIdToken();
                            signIn(auth, GoogleAuthProvider.getCredential(token, null));
                        } else error("تعذر الدخول بحساب Google");
                    }
                    @Override public void onError(GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) error("أُلغي الدخول أو تعذر إكماله");
                        else error("تعذر الدخول بحساب Google: " + e.getLocalizedMessage());
                    }
                });
        });
    }

    private void signIn(FirebaseAuth auth, AuthCredential credential) {
        auth.signInWithCredential(credential).addOnCompleteListener(activity, task -> {
            if (task.isSuccessful()) call("onSignedIn", "");
            else error("فشل تسجيل الدخول، تأكد من الرمز وحاول مرة أخرى");
        });
    }

    private void error(String message) { call("onError", message); }

    private void call(String function, String argument) {
        webView.post(() -> webView.evaluateJavascript(
            "window.licio&&licio." + function + "(" + JSONObject.quote(argument) + ")", null));
    }
}
