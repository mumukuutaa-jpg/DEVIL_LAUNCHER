package net.kdt.pojavlaunch.sponsor;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;

/** The main-screen featured partner section; existing partner pages remain separate. */
public class OfficialPartnersFragment extends Fragment {
    public static final String TAG = "OfficialPartnersFragment";

    public OfficialPartnersFragment() { super(R.layout.fragment_official_partners); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        view.findViewById(R.id.official_partners_back).setOnClickListener(v ->
                requireActivity().getOnBackPressedDispatcher().onBackPressed());
    }
}
