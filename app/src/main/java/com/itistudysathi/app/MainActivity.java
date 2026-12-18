package com.itistudysathi.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int PICK_PDF = 41;
    private static final int RC_GOOGLE_SIGN_IN = 42;

    private WebView webView;
    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private GoogleSignInClient googleSignInClient;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                pushCurrentUserToJs();
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(this, "Android");

        try {
            mAuth = FirebaseAuth.getInstance();
            db = FirebaseFirestore.getInstance();
            setupGoogleClient();
        } catch (Exception ignored) {}

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void setupGoogleClient() {
        int id = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
        if (id != 0) {
            String clientId = getString(id);
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(clientId)
                    .requestEmail()
                    .build();
            googleSignInClient = GoogleSignIn.getClient(this, gso);
        }
    }

    private void pushCurrentUserToJs() {
        if (mAuth == null) return;
        FirebaseUser user = mAuth.getCurrentUser();
        if (user != null) {
            String email = user.getEmail() != null ? user.getEmail() : "";
            String name = user.getDisplayName() != null ? user.getDisplayName() : "Student";
            String uid = user.getUid();
            evalJs("onGoogleSignInSuccess('" + escapeJs(email) + "','" + escapeJs(name) + "','" + escapeJs(uid) + "')");
        }
    }

    @JavascriptInterface
    public void googleSignIn() {
        runOnUiThread(() -> {
            if (googleSignInClient == null) {
                setupGoogleClient();
            }
            if (googleSignInClient == null) {
                evalJs("onGoogleError('Google Sign-In config missing. Firebase me Google enable karke nayi google-services.json upload karo.')");
                return;
            }
            Intent signInIntent = googleSignInClient.getSignInIntent();
            startActivityForResult(signInIntent, RC_GOOGLE_SIGN_IN);
        });
    }

    @JavascriptInterface
    public void googleSignOut() {
        runOnUiThread(() -> {
            if (mAuth != null) mAuth.signOut();
            if (googleSignInClient != null) {
                googleSignInClient.signOut().addOnCompleteListener(task -> evalJs("onGoogleSignOut()"));
            } else {
                evalJs("onGoogleSignOut()");
            }
        });
    }

    @JavascriptInterface
    public void backupToCloud(String notesJson, String profileName, String profileTrade) {
        runOnUiThread(() -> {
            if (mAuth == null || db == null) {
                evalJs("onCloudBackupResult(false,'Firebase initialize nahi hua.')");
                return;
            }
            FirebaseUser user = mAuth.getCurrentUser();
            if (user == null) {
                evalJs("onCloudBackupResult(false,'Pehle Gmail se Sign In karo.')");
                return;
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("notesJson", notesJson != null ? notesJson : "[]");
            payload.put("profileName", profileName != null ? profileName : "Student");
            payload.put("profileTrade", profileTrade != null ? profileTrade : "MECHANIC DIESEL • FIRST YEAR");
            payload.put("updatedAt", System.currentTimeMillis());

            db.collection("users")
                    .document(user.getUid())
                    .collection("backups")
                    .document("main")
                    .set(payload, SetOptions.merge())
                    .addOnSuccessListener(unused -> evalJs("onCloudBackupResult(true,'Cloud backup save ho gaya!')"))
                    .addOnFailureListener(e -> evalJs("onCloudBackupResult(false,'" + escapeJs("Backup fail: " + e.getMessage()) + "')"));
        });
    }

    @JavascriptInterface
    public void restoreFromCloud() {
        runOnUiThread(() -> {
            if (mAuth == null || db == null) {
                evalJs("onCloudRestoreResult(false,'[]','','','Firebase initialize nahi hua.')");
                return;
            }
            FirebaseUser user = mAuth.getCurrentUser();
            if (user == null) {
                evalJs("onCloudRestoreResult(false,'[]','','','Pehle Gmail se Sign In karo.')");
                return;
            }
            db.collection("users")
                    .document(user.getUid())
                    .collection("backups")
                    .document("main")
                    .get()
                    .addOnSuccessListener((DocumentSnapshot doc) -> {
                        if (doc.exists()) {
                            String notesJson = doc.getString("notesJson");
                            String name = doc.getString("profileName");
                            String trade = doc.getString("profileTrade");
                            if (notesJson == null) notesJson = "[]";
                            if (name == null) name = "";
                            if (trade == null) trade = "";
                            evalJs("onCloudRestoreResult(true,'" + escapeJs(notesJson) + "','" + escapeJs(name) + "','" + escapeJs(trade) + "','Cloud se notes restore ho gaye!')");
                        } else {
                            evalJs("onCloudRestoreResult(false,'[]','','','Is Gmail par abhi koi backup nahi mila.')");
                        }
                    })
                    .addOnFailureListener(e -> evalJs("onCloudRestoreResult(false,'[]','','','" + escapeJs("Restore fail: " + e.getMessage()) + "')"));
        });
    }

    @JavascriptInterface
    public void choosePdf() {
        runOnUiThread(() -> {
            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/pdf");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent, PICK_PDF);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No file picker found on this device.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @JavascriptInterface
    public void openPdf(String uriString) {
        runOnUiThread(() -> {
            try {
                Uri uri = Uri.parse(uriString);
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "application/pdf");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(intent, "Open PDF with"));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No PDF viewer app found on this device.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not open PDF. Try adding it again.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_PDF && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                } catch (SecurityException | IllegalArgumentException ignored) {}
                String name = getFileName(uri);
                evalJs("addPdfFromAndroid('" + escapeJs(name) + "','" + escapeJs(uri.toString()) + "')");
            }
        } else if (requestCode == RC_GOOGLE_SIGN_IN) {
            Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
            try {
                GoogleSignInAccount acct = task.getResult(ApiException.class);
                if (acct != null && acct.getIdToken() != null) {
                    AuthCredential credential = GoogleAuthProvider.getCredential(acct.getIdToken(), null);
                    mAuth.signInWithCredential(credential)
                            .addOnSuccessListener(authResult -> pushCurrentUserToJs())
                            .addOnFailureListener(e -> evalJs("onGoogleError('" + escapeJs("Firebase login fail: " + e.getMessage()) + "')"));
                } else {
                    evalJs("onGoogleError('Google token nahi mila. SHA-1 key Firebase me add karo.')");
                }
            } catch (ApiException e) {
                evalJs("onGoogleError('Google Sign-In error (" + e.getStatusCode() + "). Firebase me SHA-1 check karo.')");
            }
        }
    }

    private void evalJs(String script) {
        if (webView != null) {
            webView.post(() -> webView.evaluateJavascript(script, null));
        }
    }

    private String escapeJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }

    private String getFileName(Uri uri) {
        String result = "Study PDF";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) result = c.getString(i);
            }
        } catch (Exception ignored) {}
        return result;
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript("handleBack()", value -> {
                if ("\"exit\"".equals(value)) {
                    MainActivity.super.onBackPressed();
                }
            });
        } else {
            super.onBackPressed();
        }
    }
}
