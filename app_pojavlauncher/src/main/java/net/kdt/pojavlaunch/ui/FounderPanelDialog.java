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

        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setOnClickListener(v -> {
                String pin = input.getText() == null ? "" : input.getText().toString().trim();
                if (TextUtils.isEmpty(pin)) {
                    Toast.makeText(context, "Enter the founder PIN.", Toast.LENGTH_SHORT).show();
                    return;
                }
                positive.setEnabled(false);
                try {
                    com.google.firebase.database.FirebaseDatabase.getInstance(
                            "https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app")
                            .getReference("founder_access").child("pin").get()
                            .addOnCompleteListener(task -> {
                                if (!dialog.isShowing()) return;
                                positive.setEnabled(true);
                                if (!task.isSuccessful() || task.getResult() == null) {
                                    Toast.makeText(context, "Could not verify founder PIN.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                Object value = task.getResult().getValue();
                                String expected;
                                if (value instanceof String) {
                                    expected = ((String) value).trim();
                                } else if (value instanceof Number) {
                                    try {
                                        expected = new java.math.BigDecimal(value.toString())
                                                .stripTrailingZeros().toPlainString();
                                    } catch (NumberFormatException e) {
                                        Toast.makeText(context, "Could not verify founder PIN.", Toast.LENGTH_SHORT).show();
                                        return;
                                    }
                                } else {
                                    Toast.makeText(context, "Founder PIN is unavailable.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (TextUtils.isEmpty(expected) || !expected.equals(pin)) {
                                    Toast.makeText(context, "Incorrect founder PIN.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                dialog.dismiss();
                                showPanel(context, pin);
                                if (onUnlocked != null) onUnlocked.run();
                            });
                } catch (RuntimeException e) {
                    positive.setEnabled(true);
                    Toast.makeText(context, "Could not verify founder PIN.", Toast.LENGTH_SHORT).show();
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
