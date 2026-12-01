package com.slashpromo.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsClient;
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.DiscoveryOptions;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

public final class NearbyChatActivity extends Activity {
    private static final int PERMISSIONS_REQUEST = 1;
    private static final int MESSAGE_LIMIT = 4_000;
    private static final int HISTORY_LIMIT = 100;
    private static final int PEER_LIMIT = 30;
    private static final Strategy STRATEGY = Strategy.P2P_POINT_TO_POINT;

    private final Map<String, Button> peers = new LinkedHashMap<>();
    private final ArrayDeque<TextView> messages = new ArrayDeque<>();
    private ConnectionsClient connections;
    private String endpoint;
    private boolean verified;
    private boolean connected;
    private boolean pendingHost;
    private boolean requestingPermissions;
    private int session;
    private AlertDialog pairing;
    private TextView status;
    private LinearLayout peerList;
    private LinearLayout transcript;
    private ScrollView scroll;
    private EditText composer;
    private Button send;
    private Button host;
    private Button find;
    private Button end;
    private Button appSettings;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.apply(this, getWindow());
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);
        layout.addView(button("Back to Slashview", this::finish));
        TextView title = new TextView(this);
        title.setText("Nearby Chat");
        title.setTextSize(24);
        layout.addView(title);
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("On one phone, tap Host chat. On the other, tap Find a host. Keep this screen open on both phones.");
        layout.addView(status);
        host = button("Host chat", () -> begin(true));
        find = button("Find a host", () -> begin(false));
        end = button("End chat", () -> reset("Chat ended. Start again to reconnect."));
        layout.addView(host);
        layout.addView(find);
        layout.addView(end);
        appSettings = button("Open app permissions", () -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null))));
        appSettings.setVisibility(View.GONE);
        layout.addView(appSettings);

        peerList = new LinearLayout(this);
        peerList.setOrientation(LinearLayout.VERTICAL);
        transcript = new LinearLayout(this);
        transcript.setOrientation(LinearLayout.VERTICAL);
        LinearLayout chatContent = new LinearLayout(this);
        chatContent.setOrientation(LinearLayout.VERTICAL);
        chatContent.addView(peerList);
        chatContent.addView(transcript);
        scroll = new ScrollView(this);
        scroll.addView(chatContent);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        composer = new EditText(this);
        composer.setHint("Message");
        composer.setMaxLines(3);
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MESSAGE_LIMIT / 3)});
        layout.addView(composer);
        send = button("Send", this::sendMessage);
        layout.addView(send);
        setContentView(layout);
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(padding + insets.getSystemWindowInsetLeft(),
                    padding + insets.getSystemWindowInsetTop(),
                    padding + insets.getSystemWindowInsetRight(),
                    padding + insets.getSystemWindowInsetBottom());
            return insets;
        });
        layout.requestApplyInsets();
        updateControls(false);
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void updateControls(boolean active) {
        host.setVisibility(active ? View.GONE : View.VISIBLE);
        find.setVisibility(active ? View.GONE : View.VISIBLE);
        end.setVisibility(active ? View.VISIBLE : View.GONE);
        composer.setVisibility(connected ? View.VISIBLE : View.GONE);
        send.setVisibility(connected ? View.VISIBLE : View.GONE);
    }

    private static final String[] NEARBY_PERMISSIONS = {
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.NEARBY_WIFI_DEVICES
    };

    private boolean hasPermissions() {
        for (String permission : NEARBY_PERMISSIONS) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void begin(boolean hosting) {
        if (requestingPermissions || connections != null) return;
        appSettings.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT < 33) {
            status.setText("Nearby Chat requires Android 13 or later.");
            return;
        }
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this)
                != ConnectionResult.SUCCESS) {
            status.setText("Nearby Chat requires up-to-date Google Play services.");
            return;
        }
        if (!hasPermissions()) {
            pendingHost = hosting;
            requestingPermissions = true;
            requestPermissions(NEARBY_PERMISSIONS, PERMISSIONS_REQUEST);
            return;
        }
        startSession(hosting);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request != PERMISSIONS_REQUEST) return;
        requestingPermissions = false;
        if (isFinishing() || isDestroyed()) return;
        if (hasPermissions()) {
            startSession(pendingHost);
        } else {
            showPermissionHelp("");
        }
    }

    private void showPermissionHelp(String detail) {
        status.setText("Allow Nearby devices in Slashview’s app permissions, then try again." + detail);
        appSettings.setVisibility(View.VISIBLE);
    }

    private void startSession(boolean hosting) {
        int current = ++session;
        try {
            BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
            if (bluetooth == null || bluetooth.getAdapter() == null) {
                status.setText("This phone has no Bluetooth adapter for Nearby Chat.");
                return;
            }
            if (!bluetooth.getAdapter().isEnabled()) {
                status.setText("Turn Bluetooth on, then try again.");
                return;
            }
            WifiManager wifi = getApplicationContext().getSystemService(WifiManager.class);
            if (wifi != null && !wifi.isWifiEnabled()) {
                status.setText("Turn Wi-Fi on, then try again. You can leave it disconnected from the internet.");
                return;
            }

            connections = Nearby.getConnectionsClient(this);
            updateControls(true);
            String serviceId = getPackageName() + ".nearbychat.v1";
            if (hosting) {
                status.setText("Starting host…");
                connections.startAdvertising("Slashview chat", serviceId, lifecycle(current),
                        new AdvertisingOptions.Builder().setStrategy(STRATEGY).build())
                        .addOnSuccessListener(this, ignored -> {
                            if (current == session && endpoint == null) {
                                status.setText("Hosting. Ask the other person to tap Find a host.");
                            }
                        })
                        .addOnFailureListener(this, error -> startFailed(current, true, error));
            } else {
                status.setText("Starting search…");
                connections.startDiscovery(serviceId, discovery(current),
                        new DiscoveryOptions.Builder().setStrategy(STRATEGY).build())
                        .addOnSuccessListener(this, ignored -> {
                            if (current == session && endpoint == null) {
                                status.setText("Looking for a host…");
                            }
                        })
                        .addOnFailureListener(this, error -> startFailed(current, false, error));
            }
        } catch (SecurityException error) {
            startFailed(current, hosting, error);
        }
    }

    private void startFailed(int current, boolean hosting, Exception error) {
        if (current != session) return;
        String action = hosting ? "Could not host chat." : "Could not search for a host.";
        if (error instanceof ApiException) {
            int code = ((ApiException) error).getStatusCode();
            String reason = ConnectionsStatusCodes.getStatusCodeString(code);
            String detail = "\nNearby status: " + reason + " (" + code + ")";
            reset(action + " Try again with Bluetooth and Wi-Fi on." + detail);
            switch (code) {
                case ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_CONNECT:
                case ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_SCAN:
                case ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADVERTISE:
                case ConnectionsStatusCodes.MISSING_PERMISSION_NEARBY_WIFI_DEVICES:
                    showPermissionHelp(detail);
                    break;
                default:
                    break;
            }
        } else {
            reset(action + " Try again.");
            if (error instanceof SecurityException) showPermissionHelp("");
        }
    }

    private EndpointDiscoveryCallback discovery(int current) {
        return new EndpointDiscoveryCallback() {
            @Override
            public void onEndpointFound(String id, DiscoveredEndpointInfo info) {
                if (current != session || endpoint != null || peers.containsKey(id)
                        || peers.size() >= PEER_LIMIT) return;
                Button peer = button("Connect to Slashview • " + id, () -> connect(current, id));
                peers.put(id, peer);
                peerList.addView(peer);
            }

            @Override
            public void onEndpointLost(String id) {
                if (current != session) return;
                Button peer = peers.remove(id);
                if (peer != null) peerList.removeView(peer);
            }
        };
    }

    private void connect(int current, String id) {
        if (current != session || endpoint != null) return;
        endpoint = id;
        clearPeers();
        status.setText("Requesting connection…");
        connections.requestConnection("Slashview user", id, lifecycle(current))
                .addOnFailureListener(this, error -> {
                    if (current == session) reset("Could not connect. Try again with both phones nearby.");
                });
    }

    private ConnectionLifecycleCallback lifecycle(int current) {
        return new ConnectionLifecycleCallback() {
            @Override
            public void onConnectionInitiated(String id, ConnectionInfo info) {
                if (current != session) return;
                if (endpoint != null && !endpoint.equals(id)) {
                    connections.rejectConnection(id);
                    return;
                }
                endpoint = id;
                connections.stopAdvertising();
                connections.stopDiscovery();
                status.setText("Compare the pairing code on both phones.");
                pairing = new AlertDialog.Builder(NearbyChatActivity.this)
                        .setTitle("Confirm pairing code")
                        .setMessage("Compare this code on both phones: " + info.getAuthenticationDigits())
                        .setPositiveButton("Codes match", (dialog, which) -> accept(current, id))
                        .setNegativeButton("Reject", (dialog, which) -> reject(current, id))
                        .setOnCancelListener(dialog -> reject(current, id))
                        .show();
            }

            @Override
            public void onConnectionResult(String id, ConnectionResolution result) {
                if (current != session || !id.equals(endpoint)) return;
                if (result.getStatus().isSuccess() && verified) {
                    connected = true;
                    status.setText("Connected. Messages are available while this chat is open.");
                    updateControls(true);
                } else {
                    reset("Pairing was declined or could not finish. Try again.");
                }
            }

            @Override
            public void onDisconnected(String id) {
                if (current == session && id.equals(endpoint)) reset("The other phone disconnected.");
            }
        };
    }

    private void accept(int current, String id) {
        if (current != session || !id.equals(endpoint)) return;
        verified = true;
        status.setText("Waiting for the other phone to confirm…");
        connections.acceptConnection(id, payloads(current))
                .addOnFailureListener(this, error -> {
                    if (current == session) reset("Pairing could not finish. Try again.");
                });
    }

    private void reject(int current, String id) {
        if (current != session) return;
        connections.rejectConnection(id);
        reset("Pairing rejected.");
    }

    private PayloadCallback payloads(int current) {
        return new PayloadCallback() {
            @Override
            public void onPayloadReceived(String id, Payload payload) {
                if (current != session || !verified || !id.equals(endpoint)) return;
                if (payload.getType() != Payload.Type.BYTES) {
                    connections.cancelPayload(payload.getId());
                    return;
                }
                byte[] bytes = payload.asBytes();
                if (bytes == null || bytes.length == 0 || bytes.length > MESSAGE_LIMIT) return;
                String message = new String(bytes, StandardCharsets.UTF_8);
                if (!message.trim().isEmpty()) append("Nearby peer · " + message);
            }

            @Override
            public void onPayloadTransferUpdate(String id, PayloadTransferUpdate update) {
                if (current != session || !id.equals(endpoint)) return;
                if (update.getStatus() == PayloadTransferUpdate.Status.FAILURE
                        || update.getStatus() == PayloadTransferUpdate.Status.CANCELED) {
                    status.setText("A message transfer failed.");
                }
            }
        };
    }

    private void sendMessage() {
        if (!connected) return;
        String message = composer.getText().toString().trim();
        if (message.isEmpty()) return;
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        int current = session;
        TextView row = append("You · " + message);
        composer.setText("");
        connections.sendPayload(endpoint, Payload.fromBytes(bytes))
                .addOnFailureListener(this, error -> {
                    if (current == session) row.setText("Failed to send · " + message);
                });
    }

    private TextView append(String message) {
        if (messages.size() == HISTORY_LIMIT) transcript.removeView(messages.removeFirst());
        TextView row = new TextView(this);
        row.setText(message);
        row.setTextIsSelectable(true);
        transcript.addView(row);
        messages.addLast(row);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        return row;
    }

    private void clearPeers() {
        peerList.removeAllViews();
        peers.clear();
    }

    private void reset(String message) {
        ++session;
        if (connections != null) {
            connections.stopAdvertising();
            connections.stopDiscovery();
            connections.stopAllEndpoints();
            connections = null;
        }
        if (pairing != null) {
            pairing.dismiss();
            pairing = null;
        }
        endpoint = null;
        verified = false;
        connected = false;
        clearPeers();
        transcript.removeAllViews();
        messages.clear();
        composer.setText("");
        status.setText(message);
        updateControls(false);
    }

    @Override
    protected void onStop() {
        if (connections != null) reset("Chat ended when you left the screen.");
        super.onStop();
    }
}
