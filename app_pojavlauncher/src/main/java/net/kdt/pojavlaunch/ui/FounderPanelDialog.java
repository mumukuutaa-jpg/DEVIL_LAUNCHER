package net.kdt.pojavlaunch.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Hidden founder tools. This class is only reachable from the 7-tap version
 * trigger in Settings; no launcher button or username check grants access.
 */
public final class FounderPanelDialog {

    private FounderPanelDialog() { }

    public static void showPinPrompt(@NonNull Context context, @Nullable Runnable onUnlocked) {
        View root = LayoutInflater.from(context).inflate(R.layout.dialog_founder_pin, null);
        EditText input = root.findViewById(R.id.founder_pin_input);

        final AlertDialog[] holder = new AlertDialog[1];
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(root)
                .setPositiveButton("Unlock", null)
                .setNegativeButton("Cancel", null)
                .create();
        holder[0] = dialog;

        // Keep one cancellable request per dialog. A disconnected or incorrect
        // database can otherwise leave the button disabled indefinitely.
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final com.google.firebase.database.DatabaseReference[] pendingRef = {null};
        final com.google.firebase.database.ValueEventListener[] pendingListener = {null};
        final Runnable[] timeout = {null};
        Runnable cancelRequest = () -> {
            if (pendingRef[0] != null && pendingListener[0] != null) {
                pendingRef[0].removeEventListener(pendingListener[0]);
            }
            pendingRef[0] = null;
            pendingListener[0] = null;
            if (timeout[0] != null) main.removeCallbacks(timeout[0]);
            timeout[0] = null;
        };
        dialog.setOnDismissListener(d -> cancelRequest.run());
        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setOnClickListener(v -> {
                String pin = input.getText() == null ? "" : input.getText().toString().trim();
                if (TextUtils.isEmpty(pin)) {
                    Toast.makeText(context, "Enter the founder PIN.", Toast.LENGTH_SHORT).show();
                    return;
                }
                positive.setEnabled(false);
                positive.setText("Verifying…");
                try {
                    pendingRef[0] = com.google.firebase.database.FirebaseDatabase.getInstance(
                            "https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app")
                            .getReference("founder_access").child("pin");
                    pendingListener[0] = new com.google.firebase.database.ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull com.google.firebase.database.DataSnapshot snapshot) {
                            if (pendingListener[0] != this) return;
                            cancelRequest.run();
                            if (!dialog.isShowing()) return;
                            positive.setEnabled(true);
                            positive.setText("Unlock");
                            Object value = snapshot.getValue();
                            String expected;
                            if (value instanceof String) {
                                expected = ((String) value).trim();
                            } else if (value instanceof Number) {
                                try {
                                    expected = new java.math.BigDecimal(value.toString())
                                            .stripTrailingZeros().toPlainString();
                                } catch (NumberFormatException e) {
                                    Toast.makeText(context, "Founder PIN is invalid in Firebase.", Toast.LENGTH_LONG).show();
                                    return;
                                }
                            } else {
                                Toast.makeText(context, "Founder PIN is missing or invalid in Firebase.", Toast.LENGTH_LONG).show();
                                return;
                            }
                            if (TextUtils.isEmpty(expected) || !expected.equals(pin)) {
                                Toast.makeText(context, "Incorrect founder PIN.", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            dialog.dismiss();
                            showPanel(context, pin);
                            if (onUnlocked != null) onUnlocked.run();
                        }

                        @Override
                        public void onCancelled(@NonNull com.google.firebase.database.DatabaseError error) {
                            if (pendingListener[0] != this) return;
                            cancelRequest.run();
                            if (!dialog.isShowing()) return;
                            positive.setEnabled(true);
                            positive.setText("Unlock");
                            String message = error.getCode() == com.google.firebase.database.DatabaseError.PERMISSION_DENIED
                                    ? "PIN access denied. Check Firebase database rules."
                                    : "Could not verify PIN. Check the database and connection.";
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                        }
                    };
                    timeout[0] = () -> {
                        if (pendingListener[0] == null) return;
                        cancelRequest.run();
                        if (!dialog.isShowing()) return;
                        positive.setEnabled(true);
                        positive.setText("Unlock");
                        Toast.makeText(context, "PIN check timed out. Check the database URL, rules, and connection.",
                                Toast.LENGTH_LONG).show();
                    };
                    main.postDelayed(timeout[0], 15_000L);
                    pendingRef[0].addValueEventListener(pendingListener[0]);
                } catch (RuntimeException e) {
                    cancelRequest.run();
                    positive.setEnabled(true);
                    positive.setText("Unlock");
                    Toast.makeText(context, "Could not access the founder PIN database.", Toast.LENGTH_LONG).show();
                }
            });
        });
        dialog.show();
    }

    private static void showPanel(@NonNull Context context, @NonNull String pin) {
        View root = LayoutInflater.from(context).inflate(R.layout.dialog_founder_panel, null);
        EditText query = root.findViewById(R.id.founder_panel_query);
        Button search = root.findViewById(R.id.founder_panel_search);
        TextView result = root.findViewById(R.id.founder_panel_result);
        Spinner roles = root.findViewById(R.id.founder_panel_roles);
        Button assign = root.findViewById(R.id.founder_panel_assign);

        ArrayList<String> labels = new ArrayList<>();
        for (String role : FirebaseRoleManager.ROLES) labels.add(FirebaseRoleManager.label(role));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        roles.setAdapter(adapter);

        final String[] target = new String[2];

        search.setOnClickListener(v -> {
            String raw = query.getText() == null ? "" : query.getText().toString();
            if (TextUtils.isEmpty(raw.trim())) {
                result.setText("Enter a #tag or user ID.");
                return;
            }
            search.setEnabled(false);
            result.setText("Searching…");
            FirebaseRoleManager.findUser(raw, (uid, code, error) -> {
                search.setEnabled(true);
                if (!TextUtils.isEmpty(error) || TextUtils.isEmpty(uid)) {
                    target[0] = null;
                    target[1] = null;
                    result.setText(TextUtils.isEmpty(error) ? "User does not exist." : error);
                    return;
                }
                target[0] = uid;
                target[1] = code;
                result.setText("Selected: " + (TextUtils.isEmpty(code) ? uid : code));
            });
        });

        assign.setOnClickListener(v -> {
            if (TextUtils.isEmpty(target[0])) {
                result.setText("Search and select a user first.");
                return;
            }
            String role = FirebaseRoleManager.ROLES[roles.getSelectedItemPosition()];
            assign.setEnabled(false);
            FirebaseRoleManager.assignRole(target[0], role, pin, (success, message) -> {
                assign.setEnabled(true);
                result.setText(message);
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
            });
        });

        new AlertDialog.Builder(context)
                .setTitle("Founder Panel")
                .setView(root)
                .setPositiveButton("Done", null)
                .show();
    }
}
