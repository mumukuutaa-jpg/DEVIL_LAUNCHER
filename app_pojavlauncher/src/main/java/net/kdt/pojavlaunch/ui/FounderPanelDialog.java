package net.kdt.pojavlaunch.ui;

import android.app.AlertDialog;
import android.content.Context;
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
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;

import java.util.ArrayList;

/**
 * Hidden founder tools. This class is only reachable from the 7-tap version
 * trigger in Settings; no launcher button or username check grants access.
 */
public final class FounderPanelDialog {

    /**
     * Canonical RTDB URL (asia-southeast1). The app uses the same URL via
     * FirebaseSocialManager to keep Founder PIN verification aligned with the rest of the app.
     */
    private static final String FOUNDER_DB_URL =
            "https://devil-launcher-default-rtdb.asia-southeast1.firebasedatabase.app";
    /** Legacy/typo URL form kept for reference/tolerance in project config alignment. */
    private static final String FOUNDER_DB_URL_LEGACY =
            "https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app";

    private FounderPanelDialog() { }

    public static void showPinPrompt(@NonNull Context context, @Nullable Runnable onUnlocked) {
        View root = LayoutInflater.from(context).inflate(R.layout.dialog_founder_pin, null);
        EditText input = root.findViewById(R.id.founder_pin_input);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(root)
                .setPositiveButton("Unlock", null)
                .setNegativeButton("Cancel", null)
                .create();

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
                    FirebaseSocialManager.db()
                            .getReference("founder_access").child("pin").get()
                            .addOnCompleteListener(task -> {
                                if (!dialog.isShowing()) return;
                                positive.setEnabled(true);
                                if (!task.isSuccessful()) {
                                    Exception ex = task.getException();
                                    String msg = ex != null && ex.getMessage() != null
                                            ? "Could not verify founder PIN: " + ex.getMessage()
                                            : "Could not verify founder PIN. Check connection and try again.";
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (task.getResult() == null || !task.getResult().exists()) {
                                    Toast.makeText(context, "Founder PIN is unavailable.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                Object value = task.getResult().getValue();
                                if (value == null) {
                                    Toast.makeText(context, "Founder PIN is unavailable.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                String expected = String.valueOf(value).trim();
                                if (TextUtils.isEmpty(expected)) {
                                    Toast.makeText(context, "Founder PIN is unavailable.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (!expected.equals(pin)) {
                                    Toast.makeText(context, "Incorrect founder PIN.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                dialog.dismiss();
                                showPanel(context, pin);
                                if (onUnlocked != null) onUnlocked.run();
                            });
                } catch (RuntimeException e) {
                    positive.setEnabled(true);
                    String msg = e.getMessage() != null
                            ? "Could not verify founder PIN: " + e.getMessage()
                            : "Could not verify founder PIN.";
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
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
