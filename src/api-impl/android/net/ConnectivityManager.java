/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * core/java/android/net/ConnectivityManager.java,
 * services/core/java/com/android/server/ConnectivityService.java,
 * services/core/java/com/android/server/net/NetworkPolicyManagerService.java and
 * core/java/android/provider/Settings.java at android-security-10.0.0_r75, Apache License 2.0; see
 * doc/AOSP.md.
 */

package android.net;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UnsupportedAppUsage;
import android.atl.ATLLoadedApp;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.Parcelable;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class ProxyInfo {}

/**
 * The app's view of the device slot's default network, its one network. The app-side half is
 * AOSP's ConnectivityManager; the system half, ConnectivityService's requests, callbacks and
 * CONNECTIVITY_ACTION, runs here per app: the device slot's delivery thread calls networkChanged
 * when the network changes, and each callback's messages go to its Handler. One per app
 * (ATLLoadedApp.connectivityManager). Not ported: PendingIntent requests, process binding,
 * keepalives and network activity listeners (:=general-todo::ATL-200=:).
 */
public class ConnectivityManager {
    private static final String TAG = "ConnectivityManager";

    /* Copyright (C) 2008 The Android Open Source Project */
    @Deprecated
    public static final String CONNECTIVITY_ACTION = "android.net.conn.CONNECTIVITY_CHANGE";
    public static final String ACTION_CAPTIVE_PORTAL_SIGN_IN = "android.net.conn.CAPTIVE_PORTAL";
    @Deprecated
    public static final String EXTRA_NETWORK_INFO = "networkInfo";
    @Deprecated
    public static final String EXTRA_NETWORK_TYPE = "networkType";
    @Deprecated
    public static final String EXTRA_IS_FAILOVER = "isFailover";
    @Deprecated
    public static final String EXTRA_OTHER_NETWORK_INFO = "otherNetwork";
    public static final String EXTRA_NO_CONNECTIVITY = "noConnectivity";
    public static final String EXTRA_REASON = "reason";
    @Deprecated
    public static final String EXTRA_EXTRA_INFO = "extraInfo";
    /** @hide */
    public static final String EXTRA_INET_CONDITION = "inetCondition";
    public static final String EXTRA_CAPTIVE_PORTAL = "android.net.extra.CAPTIVE_PORTAL";
    public static final String EXTRA_CAPTIVE_PORTAL_URL = "android.net.extra.CAPTIVE_PORTAL_URL";
    @Deprecated
    public static final String ACTION_BACKGROUND_DATA_SETTING_CHANGED =
            "android.net.conn.BACKGROUND_DATA_SETTING_CHANGED";
    public static final String EXTRA_NETWORK = "android.net.extra.NETWORK";
    public static final String EXTRA_NETWORK_REQUEST = "android.net.extra.NETWORK_REQUEST";
    public static final String ACTION_RESTRICT_BACKGROUND_CHANGED =
            "android.net.conn.RESTRICT_BACKGROUND_CHANGED";

    /** @hide */
    public static final int TYPE_NONE        = -1;
    @Deprecated
    public static final int TYPE_MOBILE      = 0;
    @Deprecated
    public static final int TYPE_WIFI        = 1;
    @Deprecated
    public static final int TYPE_MOBILE_MMS  = 2;
    @Deprecated
    public static final int TYPE_MOBILE_SUPL = 3;
    @Deprecated
    public static final int TYPE_MOBILE_DUN  = 4;
    @Deprecated
    public static final int TYPE_MOBILE_HIPRI = 5;
    @Deprecated
    public static final int TYPE_WIMAX       = 6;
    @Deprecated
    public static final int TYPE_BLUETOOTH   = 7;
    @Deprecated
    public static final int TYPE_DUMMY       = 8;
    @Deprecated
    public static final int TYPE_ETHERNET    = 9;
    /** @hide */
    @Deprecated
    public static final int TYPE_MOBILE_FOTA = 10;
    /** @hide */
    @Deprecated
    public static final int TYPE_MOBILE_IMS  = 11;
    /** @hide */
    @Deprecated
    public static final int TYPE_MOBILE_CBS  = 12;
    /** @hide */
    @Deprecated
    public static final int TYPE_WIFI_P2P    = 13;
    /** @hide */
    @Deprecated
    public static final int TYPE_MOBILE_IA = 14;
    /** @hide */
    @Deprecated
    public static final int TYPE_MOBILE_EMERGENCY = 15;
    /** @hide */
    @Deprecated
    public static final int TYPE_PROXY = 16;
    @Deprecated
    public static final int TYPE_VPN = 17;
    /** @hide */
    @Deprecated
    public static final int TYPE_TEST = 18;
    /** @hide */
    public static final int MAX_RADIO_TYPE = TYPE_TEST;
    /** @hide */
    public static final int MAX_NETWORK_TYPE = TYPE_TEST;
    private static final int MIN_NETWORK_TYPE = TYPE_MOBILE;
    @Deprecated
    public static final int DEFAULT_NETWORK_PREFERENCE = TYPE_WIFI;
    /** @hide */
    public static final int REQUEST_ID_UNSET = 0;
    private static final NetworkRequest ALREADY_UNREGISTERED =
            new NetworkRequest.Builder().clearCapabilities().build();
    /** @hide */
    public static final int NETID_UNSET = 0;

    public static final int MULTIPATH_PREFERENCE_HANDOVER = 1 << 0;
    public static final int MULTIPATH_PREFERENCE_RELIABILITY = 1 << 1;
    public static final int MULTIPATH_PREFERENCE_PERFORMANCE = 1 << 2;
    public static final int RESTRICT_BACKGROUND_STATUS_DISABLED = 1;
    public static final int RESTRICT_BACKGROUND_STATUS_WHITELISTED = 2;
    public static final int RESTRICT_BACKGROUND_STATUS_ENABLED = 3;

    /** @hide */
    public static final int CALLBACK_PRECHECK            = 0x00080001;
    /** @hide */
    public static final int CALLBACK_AVAILABLE           = 0x00080002;
    /** @hide arg1 = TTL */
    public static final int CALLBACK_LOSING              = 0x00080003;
    /** @hide */
    public static final int CALLBACK_LOST                = 0x00080004;
    /** @hide */
    public static final int CALLBACK_UNAVAIL             = 0x00080005;
    /** @hide */
    public static final int CALLBACK_CAP_CHANGED         = 0x00080006;
    /** @hide */
    public static final int CALLBACK_IP_CHANGED          = 0x00080007;
    /** @hide */
    public static final int CALLBACK_SUSPENDED           = 0x00080009;
    /** @hide */
    public static final int CALLBACK_RESUMED             = 0x0008000a;
    /** @hide */
    public static final int CALLBACK_BLK_CHANGED         = 0x0008000b;

    private static final int LISTEN  = 1;
    private static final int REQUEST = 2;

    private final ATLLoadedApp mApp;

    // AOSP's sCallbacks, per app; it also guards the system half's state below
    private final HashMap<NetworkRequest, NetworkCallback> mCallbacks = new HashMap<>();
    private CallbackHandler mCallbackHandler; // on the app's ConnectivityThread
    private HandlerThread mConnectivityThread;

    // ConnectivityService's requests, in registration order
    private final ArrayList<NetworkRequestInfo> mRequests = new ArrayList<>();
    private int mNextRequestId = 1;
    // the device slot calls networkChanged and, at the app's end, appEnded
    private boolean mWatching;
    private boolean mEnded;
    private DeviceNetwork mLastNetwork; // as CONNECTIVITY_ACTION last announced it

    /** @hide The app's manager: ATLLoadedApp.connectivityManager. */
    public ConnectivityManager(ATLLoadedApp app) {
        mApp = app;
    }

    /** The device slot's default network (src/slots/device.h, struct device_network). */
    static final class DeviceNetwork {
        boolean connected, validated, metered, restricted;
        int transports; // a bit per NetworkCapabilities.TRANSPORT_*
        String iface;   // "" when the host doesn't say
        int id;         // changes when the network is replaced
    }

    private static native void nativeGetNetwork(DeviceNetwork out);
    // from now on networkChanged runs at each change of the device's network, and appEnded at the
    // app's end, both on the device slot's delivery thread
    private static native void nativeWatch(ATLLoadedApp app, ConnectivityManager manager);

    /* Copyright (C) 2008 The Android Open Source Project */
    @Deprecated
    public static boolean isNetworkTypeValid(int networkType) {
        return MIN_NETWORK_TYPE <= networkType && networkType <= MAX_NETWORK_TYPE;
    }

    /** @hide */
    @Deprecated
    @UnsupportedAppUsage
    public static String getNetworkTypeName(int type) {
        switch (type) {
          case TYPE_NONE:
                return "NONE";
            case TYPE_MOBILE:
                return "MOBILE";
            case TYPE_WIFI:
                return "WIFI";
            case TYPE_MOBILE_MMS:
                return "MOBILE_MMS";
            case TYPE_MOBILE_SUPL:
                return "MOBILE_SUPL";
            case TYPE_MOBILE_DUN:
                return "MOBILE_DUN";
            case TYPE_MOBILE_HIPRI:
                return "MOBILE_HIPRI";
            case TYPE_WIMAX:
                return "WIMAX";
            case TYPE_BLUETOOTH:
                return "BLUETOOTH";
            case TYPE_DUMMY:
                return "DUMMY";
            case TYPE_ETHERNET:
                return "ETHERNET";
            case TYPE_MOBILE_FOTA:
                return "MOBILE_FOTA";
            case TYPE_MOBILE_IMS:
                return "MOBILE_IMS";
            case TYPE_MOBILE_CBS:
                return "MOBILE_CBS";
            case TYPE_WIFI_P2P:
                return "WIFI_P2P";
            case TYPE_MOBILE_IA:
                return "MOBILE_IA";
            case TYPE_MOBILE_EMERGENCY:
                return "MOBILE_EMERGENCY";
            case TYPE_PROXY:
                return "PROXY";
            case TYPE_VPN:
                return "VPN";
            default:
                return Integer.toString(type);
        }
    }

    /** @hide */
    @Deprecated
    @UnsupportedAppUsage
    public static boolean isNetworkTypeMobile(int networkType) {
        switch (networkType) {
            case TYPE_MOBILE:
            case TYPE_MOBILE_MMS:
            case TYPE_MOBILE_SUPL:
            case TYPE_MOBILE_DUN:
            case TYPE_MOBILE_HIPRI:
            case TYPE_MOBILE_FOTA:
            case TYPE_MOBILE_IMS:
            case TYPE_MOBILE_CBS:
            case TYPE_MOBILE_IA:
            case TYPE_MOBILE_EMERGENCY:
                return true;
            default:
                return false;
        }
    }

    /** @hide */
    @Deprecated
    public static boolean isNetworkTypeWifi(int networkType) {
        switch (networkType) {
            case TYPE_WIFI:
            case TYPE_WIFI_P2P:
                return true;
            default:
                return false;
        }
    }

    @Deprecated
    public void setNetworkPreference(int preference) {
    }

    @Deprecated
    public int getNetworkPreference() {
        return TYPE_NONE;
    }

    @Deprecated
    public boolean getBackgroundDataSetting() {
        // assume that background data is allowed; final authority is
        // NetworkInfo which may be blocked.
        return true;
    }

    /** @hide */
    public static String getCallbackName(int whichCallback) {
        switch (whichCallback) {
            case CALLBACK_PRECHECK:     return "CALLBACK_PRECHECK";
            case CALLBACK_AVAILABLE:    return "CALLBACK_AVAILABLE";
            case CALLBACK_LOSING:       return "CALLBACK_LOSING";
            case CALLBACK_LOST:         return "CALLBACK_LOST";
            case CALLBACK_UNAVAIL:      return "CALLBACK_UNAVAIL";
            case CALLBACK_CAP_CHANGED:  return "CALLBACK_CAP_CHANGED";
            case CALLBACK_IP_CHANGED:   return "CALLBACK_IP_CHANGED";
            case CALLBACK_SUSPENDED:    return "CALLBACK_SUSPENDED";
            case CALLBACK_RESUMED:      return "CALLBACK_RESUMED";
            case CALLBACK_BLK_CHANGED:  return "CALLBACK_BLK_CHANGED";
            default:
                return Integer.toString(whichCallback);
        }
    }

    @Deprecated
    @Nullable
    public NetworkInfo getActiveNetworkInfo() {
        enforceAccessPermission();
        DeviceNetwork network = readNetwork();
        return network.connected ? networkInfoOf(network) : null;
    }

    @Nullable
    public Network getActiveNetwork() {
        enforceAccessPermission();
        DeviceNetwork network = readNetwork();
        return network.connected ? new Network(network.id) : null;
    }

    @Deprecated
    @Nullable
    public NetworkInfo getNetworkInfo(int networkType) {
        enforceAccessPermission();
        return networkInfoOfType(readNetwork(), networkType);
    }

    @Deprecated
    @Nullable
    public NetworkInfo getNetworkInfo(@Nullable Network network) {
        enforceAccessPermission();
        DeviceNetwork device = readNetwork();
        return isDevice(network, device) ? networkInfoOf(device) : null;
    }

    @Deprecated
    @NonNull
    public NetworkInfo[] getAllNetworkInfo() {
        enforceAccessPermission();
        DeviceNetwork network = readNetwork();
        final ArrayList<NetworkInfo> result = new ArrayList<>();
        for (int networkType = 0; networkType <= MAX_NETWORK_TYPE; networkType++) {
            NetworkInfo info = networkInfoOfType(network, networkType);
            if (info != null) {
                result.add(info);
            }
        }
        return result.toArray(new NetworkInfo[result.size()]);
    }

    @NonNull
    public Network[] getAllNetworks() {
        enforceAccessPermission();
        DeviceNetwork network = readNetwork();
        return network.connected ? new Network[] {new Network(network.id)} : new Network[0];
    }

    @Nullable
    public LinkProperties getLinkProperties(@Nullable Network network) {
        enforceAccessPermission();
        DeviceNetwork device = readNetwork();
        return isDevice(network, device) ? linkPropertiesOf(device) : null;
    }

    @Nullable
    public NetworkCapabilities getNetworkCapabilities(@Nullable Network network) {
        enforceAccessPermission();
        DeviceNetwork device = readNetwork();
        return isDevice(network, device) ? capabilitiesOf(device) : null;
    }

    public boolean isActiveNetworkMetered() {
        enforceAccessPermission();
        final NetworkCapabilities caps = getNetworkCapabilities(getActiveNetwork());
        if (caps != null) {
            return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        } else {
            // Always return the most conservative value
            return true;
        }
    }

    /* Copyright (C) 2011 The Android Open Source Project: getRestrictBackgroundByCaller's, for an
     * app the user didn't exempt from data saver (the device's restricted network) */
    public int getRestrictBackgroundStatus() {
        mApp.enforcePermission(Manifest.permission.ACCESS_NETWORK_STATE, "NetworkPolicy");
        return readNetwork().restricted ? RESTRICT_BACKGROUND_STATUS_ENABLED
                                        : RESTRICT_BACKGROUND_STATUS_DISABLED;
    }

    @Nullable
    public ProxyInfo getDefaultProxy() {
        return null;
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    /**
     * Base class for {@code NetworkRequest} callbacks. Used for notifications about network
     * changes. Should be extended by applications wanting notifications.
     *
     * A {@code NetworkCallback} is registered by calling
     * {@link #requestNetwork(NetworkRequest, NetworkCallback)},
     * {@link #registerNetworkCallback(NetworkRequest, NetworkCallback)},
     * or {@link #registerDefaultNetworkCallback(NetworkCallback)}. A {@code NetworkCallback} is
     * unregistered by calling {@link #unregisterNetworkCallback(NetworkCallback)}.
     * A {@code NetworkCallback} should be registered at most once at any time.
     * A {@code NetworkCallback} that has been unregistered can be registered again.
     */
    public static class NetworkCallback {
        /** @hide */
        public void onPreCheck(@NonNull Network network) {}

        /** @hide */
        public void onAvailable(@NonNull Network network,
                @NonNull NetworkCapabilities networkCapabilities,
                @NonNull LinkProperties linkProperties, boolean blocked) {
            // Internally only this method is called when a new network is available, and
            // it calls the callback in the same way and order that older versions used
            // to call so as not to change the behavior.
            onAvailable(network);
            if (!networkCapabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)) {
                onNetworkSuspended(network);
            }
            onCapabilitiesChanged(network, networkCapabilities);
            onLinkPropertiesChanged(network, linkProperties);
            onBlockedStatusChanged(network, blocked);
        }

        public void onAvailable(@NonNull Network network) {}

        public void onLosing(@NonNull Network network, int maxMsToLive) {}

        public void onLost(@NonNull Network network) {}

        public void onUnavailable() {}

        public void onCapabilitiesChanged(@NonNull Network network,
                @NonNull NetworkCapabilities networkCapabilities) {}

        public void onLinkPropertiesChanged(@NonNull Network network,
                @NonNull LinkProperties linkProperties) {}

        /** @hide */
        public void onNetworkSuspended(@NonNull Network network) {}

        /** @hide */
        public void onNetworkResumed(@NonNull Network network) {}

        public void onBlockedStatusChanged(@NonNull Network network, boolean blocked) {}

        private NetworkRequest networkRequest;
    }

    private class CallbackHandler extends Handler {
        private static final String TAG = "ConnectivityManager.CallbackHandler";

        CallbackHandler(Looper looper) {
            super(looper);
        }

        CallbackHandler(Handler handler) {
            this(checkNotNull(handler, "Handler cannot be null.").getLooper());
        }

        @Override
        public void handleMessage(Message message) {
            final NetworkRequest request = getObject(message, NetworkRequest.class);
            final Network network = getObject(message, Network.class);
            final NetworkCallback callback;
            synchronized (mCallbacks) {
                callback = mCallbacks.get(request);
                if (callback == null) {
                    Log.w(TAG,
                            "callback not found for " + getCallbackName(message.what) + " message");
                    return;
                }
                if (message.what == CALLBACK_UNAVAIL) {
                    mCallbacks.remove(request);
                    callback.networkRequest = ALREADY_UNREGISTERED;
                }
            }

            switch (message.what) {
                case CALLBACK_PRECHECK: {
                    callback.onPreCheck(network);
                    break;
                }
                case CALLBACK_AVAILABLE: {
                    NetworkCapabilities cap = getObject(message, NetworkCapabilities.class);
                    LinkProperties lp = getObject(message, LinkProperties.class);
                    callback.onAvailable(network, cap, lp, message.arg1 != 0);
                    break;
                }
                case CALLBACK_LOSING: {
                    callback.onLosing(network, message.arg1);
                    break;
                }
                case CALLBACK_LOST: {
                    callback.onLost(network);
                    break;
                }
                case CALLBACK_UNAVAIL: {
                    callback.onUnavailable();
                    break;
                }
                case CALLBACK_CAP_CHANGED: {
                    NetworkCapabilities cap = getObject(message, NetworkCapabilities.class);
                    callback.onCapabilitiesChanged(network, cap);
                    break;
                }
                case CALLBACK_IP_CHANGED: {
                    LinkProperties lp = getObject(message, LinkProperties.class);
                    callback.onLinkPropertiesChanged(network, lp);
                    break;
                }
                case CALLBACK_SUSPENDED: {
                    callback.onNetworkSuspended(network);
                    break;
                }
                case CALLBACK_RESUMED: {
                    callback.onNetworkResumed(network);
                    break;
                }
                case CALLBACK_BLK_CHANGED: {
                    boolean blocked = message.arg1 != 0;
                    callback.onBlockedStatusChanged(network, blocked);
                }
            }
        }

        private <T> T getObject(Message msg, Class<T> c) {
            return (T) msg.getData().getParcelable(c.getSimpleName());
        }
    }

    // AOSP's process-wide ConnectivityThread: the app's own, made on the app's side; the watch
    // quits it at the app's end
    private CallbackHandler getDefaultHandler() {
        synchronized (mCallbacks) {
            if (mCallbackHandler == null) {
                mConnectivityThread = new HandlerThread("ConnectivityThread");
                mConnectivityThread.start();
                mCallbackHandler = new CallbackHandler(mConnectivityThread.getLooper());
                watch();
            }
            return mCallbackHandler;
        }
    }

    private NetworkRequest sendRequestForNetwork(NetworkCapabilities need, NetworkCallback callback,
            int timeoutMs, int action, int legacyType, CallbackHandler handler) {
        checkCallbackNotNull(callback);
        if (!(action == REQUEST || need != null)) {
            throw new IllegalArgumentException("null NetworkCapabilities");
        }
        final NetworkRequest request;
        synchronized(mCallbacks) {
            if (callback.networkRequest != null
                    && callback.networkRequest != ALREADY_UNREGISTERED) {
                // TODO: throw exception instead and enforce 1:1 mapping of callbacks
                // and requests (http://b/20701525).
                Log.e(TAG, "NetworkCallback was already registered");
            }
            if (action == LISTEN) {
                request = listenForNetwork(need, handler);
            } else {
                request = requestNetwork(need, handler, timeoutMs, legacyType);
            }
            if (request != null) {
                mCallbacks.put(request, callback);
            }
            callback.networkRequest = request;
        }
        return request;
    }

    /** @hide */
    public void requestNetwork(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback, int timeoutMs, int legacyType,
            @NonNull Handler handler) {
        CallbackHandler cbHandler = new CallbackHandler(handler);
        NetworkCapabilities nc = request.networkCapabilities;
        sendRequestForNetwork(nc, networkCallback, timeoutMs, REQUEST, legacyType, cbHandler);
    }

    public void requestNetwork(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback) {
        requestNetwork(request, networkCallback, getDefaultHandler());
    }

    public void requestNetwork(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback, @NonNull Handler handler) {
        CallbackHandler cbHandler = new CallbackHandler(handler);
        requestNetwork(request, networkCallback, 0, TYPE_NONE, cbHandler);
    }

    public void requestNetwork(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback, int timeoutMs) {
        checkTimeout(timeoutMs);
        requestNetwork(request, networkCallback, timeoutMs, TYPE_NONE, getDefaultHandler());
    }

    public void requestNetwork(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback, @NonNull Handler handler, int timeoutMs) {
        checkTimeout(timeoutMs);
        CallbackHandler cbHandler = new CallbackHandler(handler);
        requestNetwork(request, networkCallback, timeoutMs, TYPE_NONE, cbHandler);
    }

    private static void checkCallbackNotNull(NetworkCallback callback) {
        checkNotNull(callback, "null NetworkCallback");
    }

    private static void checkTimeout(int timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be strictly positive.");
        }
    }

    public void registerNetworkCallback(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback) {
        registerNetworkCallback(request, networkCallback, getDefaultHandler());
    }

    public void registerNetworkCallback(@NonNull NetworkRequest request,
            @NonNull NetworkCallback networkCallback, @NonNull Handler handler) {
        CallbackHandler cbHandler = new CallbackHandler(handler);
        NetworkCapabilities nc = request.networkCapabilities;
        sendRequestForNetwork(nc, networkCallback, 0, LISTEN, TYPE_NONE, cbHandler);
    }

    public void registerDefaultNetworkCallback(@NonNull NetworkCallback networkCallback) {
        registerDefaultNetworkCallback(networkCallback, getDefaultHandler());
    }

    public void registerDefaultNetworkCallback(@NonNull NetworkCallback networkCallback,
            @NonNull Handler handler) {
        // This works because if the NetworkCapabilities are null,
        // ConnectivityService takes them from the default request.
        //
        // Since the capabilities are exactly the same as the default request's
        // capabilities, this request is guaranteed, at all times, to be
        // satisfied by the same network, if any, that satisfies the default
        // request, i.e., the system default network.
        CallbackHandler cbHandler = new CallbackHandler(handler);
        sendRequestForNetwork(null /* NetworkCapabilities need */, networkCallback, 0,
                REQUEST, TYPE_NONE, cbHandler);
    }

    public void unregisterNetworkCallback(@NonNull NetworkCallback networkCallback) {
        checkCallbackNotNull(networkCallback);
        final List<NetworkRequest> reqs = new ArrayList<>();
        // Find all requests associated to this callback and stop callback triggers immediately.
        // Callback is reusable immediately. http://b/20701525, http://b/35921499.
        synchronized (mCallbacks) {
            if (networkCallback.networkRequest == null) {
                throw new IllegalArgumentException("NetworkCallback was not registered");
            }
            if (networkCallback.networkRequest == ALREADY_UNREGISTERED) {
                Log.d(TAG, "NetworkCallback was already unregistered");
                return;
            }
            for (Map.Entry<NetworkRequest, NetworkCallback> e : mCallbacks.entrySet()) {
                if (e.getValue() == networkCallback) {
                    reqs.add(e.getKey());
                }
            }
            // TODO: throw exception if callback was registered more than once (http://b/20701525).
            for (NetworkRequest r : reqs) {
                releaseNetworkRequest(r);
                // Only remove mapping if rpc was successful.
                mCallbacks.remove(r);
            }
            networkCallback.networkRequest = ALREADY_UNREGISTERED;
        }
    }

    private static <T> T checkNotNull(T reference, Object errorMessage) {
        if (reference == null) {
            throw new NullPointerException(String.valueOf(errorMessage));
        }
        return reference;
    }

    /* Copyright (C) 2008 The Android Open Source Project: ConnectivityService's half, for this app;
     * its state is under mCallbacks */

    private static final class NetworkRequestInfo {
        final NetworkRequest request;
        final CallbackHandler handler;
        Runnable timeout;
        // what the callback was last told: the network satisfying the request (NETID_UNSET: none),
        // its capabilities and link properties
        int netId = NETID_UNSET;
        NetworkCapabilities capabilities;
        LinkProperties linkProperties;

        NetworkRequestInfo(NetworkRequest request, CallbackHandler handler) {
            this.request = request;
            this.handler = handler;
        }
    }

    private void enforceAccessPermission() {
        mApp.enforcePermission(Manifest.permission.ACCESS_NETWORK_STATE, "ConnectivityService");
    }

    /* Copyright (C) 2006 The Android Open Source Project: Settings'
     * checkAndNoteChangeNetworkStateOperation, without app ops */
    private void enforceChangePermission() {
        String[] permissions = {Manifest.permission.CHANGE_NETWORK_STATE,
                                Manifest.permission.WRITE_SETTINGS};
        for (String permission : permissions) {
            if (mApp.checkPermission(permission) == PackageManager.PERMISSION_GRANTED)
                return;
        }
        // prepare string to throw SecurityException
        StringBuilder exceptionMessage = new StringBuilder();
        exceptionMessage.append(mApp.pkg.packageName);
        exceptionMessage.append(" was not granted ");
        exceptionMessage.append(" either of these permissions: ");
        for (int i = 0; i < permissions.length; i++) {
            exceptionMessage.append(permissions[i]);
            exceptionMessage.append((i == permissions.length - 1) ? "." : ", ");
        }
        throw new SecurityException(exceptionMessage.toString());
    }

    private void enforceConnectivityRestrictedNetworksPermission() {
        try {
            mApp.enforcePermission("android.permission.CONNECTIVITY_USE_RESTRICTED_NETWORKS",
                                   "ConnectivityService");
            return;
        } catch (SecurityException e) { /* fallback to ConnectivityInternalPermission */ }
        String[] permissions = {Manifest.permission.CONNECTIVITY_INTERNAL,
                                "android.permission.MAINLINE_NETWORK_STACK"};
        for (String permission : permissions) {
            if (mApp.checkPermission(permission) == PackageManager.PERMISSION_GRANTED)
                return;
        }
        throw new SecurityException("Requires one of the following permissions: "
                + String.join(", ", permissions) + ".");
    }

    private static NetworkCapabilities createDefaultNetworkCapabilitiesForUid(int uid) {
        final NetworkCapabilities netCap = new NetworkCapabilities();
        netCap.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        netCap.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED);
        netCap.removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        netCap.setSingleUid(uid);
        return netCap;
    }

    private void ensureRequestableCapabilities(NetworkCapabilities networkCapabilities) {
        final String badCapability = networkCapabilities.describeFirstNonRequestableCapability();
        if (badCapability != null) {
            throw new IllegalArgumentException("Cannot request network with " + badCapability);
        }
    }

    private void ensureSufficientPermissionsForRequest(NetworkCapabilities nc) {
        if (null != nc.getSSID()) {
            throw new SecurityException("Insufficient permissions to request a specific SSID");
        }
        if (nc.hasSignalStrength()) {
            throw new SecurityException(
                    "Insufficient permissions to request a specific signal strength");
        }
    }

    private void ensureValidNetworkSpecifier(NetworkCapabilities nc) {
        if (nc == null) {
            return;
        }
        NetworkSpecifier ns = nc.getNetworkSpecifier();
        if (ns == null) {
            return;
        }
        MatchAllNetworkSpecifier.checkNotMatchAllNetworkSpecifier(ns);
        ns.assertValidFromUid(mApp.pkg.applicationInfo.uid);
    }

    private void enforceNetworkRequestPermissions(NetworkCapabilities networkCapabilities) {
        if (networkCapabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) == false) {
            enforceConnectivityRestrictedNetworksPermission();
        } else {
            enforceChangePermission();
        }
    }

    private NetworkRequest requestNetwork(NetworkCapabilities networkCapabilities,
            CallbackHandler handler, int timeoutMs, int legacyType) {
        final NetworkRequest.Type type = (networkCapabilities == null)
                ? NetworkRequest.Type.TRACK_DEFAULT
                : NetworkRequest.Type.REQUEST;
        // If the requested networkCapabilities is null, take them instead from
        // the default network request. This allows callers to keep track of
        // the system default network.
        if (type == NetworkRequest.Type.TRACK_DEFAULT) {
            networkCapabilities =
                    createDefaultNetworkCapabilitiesForUid(mApp.pkg.applicationInfo.uid);
            enforceAccessPermission();
        } else {
            networkCapabilities = new NetworkCapabilities(networkCapabilities);
            enforceNetworkRequestPermissions(networkCapabilities);
        }
        ensureRequestableCapabilities(networkCapabilities);
        ensureSufficientPermissionsForRequest(networkCapabilities);
        networkCapabilities.setSingleUid(mApp.pkg.applicationInfo.uid);

        if (timeoutMs < 0) {
            throw new IllegalArgumentException("Bad timeout specified");
        }
        ensureValidNetworkSpecifier(networkCapabilities);

        NetworkRequest networkRequest = new NetworkRequest(networkCapabilities, legacyType,
                mNextRequestId++, type);
        NetworkRequestInfo nri = new NetworkRequestInfo(networkRequest, handler);
        handleRegisterNetworkRequest(nri);
        if (timeoutMs > 0 && nri.netId == NETID_UNSET) {
            nri.timeout = () -> handleTimedOutNetworkRequest(nri);
            handler.postDelayed(nri.timeout, timeoutMs);
        }
        return networkRequest;
    }

    // hasWifiNetworkListenPermission
    private boolean isWifiListenWithPermission(NetworkCapabilities nc) {
        if (nc == null) {
            return false;
        }
        int[] transportTypes = nc.getTransportTypes();
        if (transportTypes.length != 1 || transportTypes[0] != NetworkCapabilities.TRANSPORT_WIFI) {
            return false;
        }
        return mApp.checkPermission(Manifest.permission.ACCESS_WIFI_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private NetworkRequest listenForNetwork(NetworkCapabilities networkCapabilities,
            CallbackHandler handler) {
        if (!isWifiListenWithPermission(networkCapabilities)) {
            enforceAccessPermission();
        }

        NetworkCapabilities nc = new NetworkCapabilities(networkCapabilities);
        ensureSufficientPermissionsForRequest(networkCapabilities);
        nc.setSingleUid(mApp.pkg.applicationInfo.uid);
        // Apps without the CHANGE_NETWORK_STATE permission can't use background networks, so
        // make all their listens include NET_CAPABILITY_FOREGROUND. That way, they will get
        // onLost and onAvailable callbacks when networks move in and out of the background.
        if (mApp.checkPermission(Manifest.permission.CHANGE_NETWORK_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            nc.addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND);
        }
        ensureValidNetworkSpecifier(nc);

        NetworkRequest networkRequest = new NetworkRequest(nc, TYPE_NONE, mNextRequestId++,
                NetworkRequest.Type.LISTEN);
        handleRegisterNetworkRequest(new NetworkRequestInfo(networkRequest, handler));
        return networkRequest;
    }

    private void handleRegisterNetworkRequest(NetworkRequestInfo nri) {
        watch(); // before the read: a change after it reaches this request
        mRequests.add(nri);
        DeviceNetwork network = readNetwork();
        if (satisfies(network, nri)) {
            notifyNetworkAvailable(network, nri);
        }
    }

    private void handleTimedOutNetworkRequest(NetworkRequestInfo nri) {
        synchronized (mCallbacks) {
            if (!mRequests.contains(nri) || nri.netId != NETID_UNSET) {
                return;
            }
            mRequests.remove(nri);
            callCallbackForRequest(nri, null, CALLBACK_UNAVAIL);
        }
    }

    private void releaseNetworkRequest(NetworkRequest request) {
        for (NetworkRequestInfo nri : mRequests) {
            if (nri.request.equals(request)) {
                mRequests.remove(nri);
                if (nri.timeout != null) {
                    nri.handler.removeCallbacks(nri.timeout);
                }
                return;
            }
        }
    }

    private void notifyNetworkAvailable(DeviceNetwork network, NetworkRequestInfo nri) {
        if (nri.timeout != null) {
            nri.handler.removeCallbacks(nri.timeout);
            nri.timeout = null;
        }
        nri.netId = network.id;
        nri.capabilities = capabilitiesOf(network);
        nri.linkProperties = linkPropertiesOf(network);
        callCallbackForRequest(nri, network, CALLBACK_AVAILABLE);
    }

    private void callCallbackForRequest(NetworkRequestInfo nri, DeviceNetwork network,
                                        int notificationType) {
        Bundle bundle = new Bundle();
        putParcelable(bundle, new NetworkRequest(nri.request));
        Message msg = Message.obtain();
        if (notificationType != CALLBACK_UNAVAIL) {
            putParcelable(bundle, new Network(nri.netId));
        }
        switch (notificationType) {
            case CALLBACK_AVAILABLE: {
                putParcelable(bundle, new NetworkCapabilities(nri.capabilities));
                putParcelable(bundle, new LinkProperties(nri.linkProperties));
                // arg1, the blocked status: no uid policy blocks an app (:=general-todo::ATL-201=:)
                msg.arg1 = 0;
                break;
            }
            case CALLBACK_CAP_CHANGED: {
                putParcelable(bundle, new NetworkCapabilities(nri.capabilities));
                break;
            }
            case CALLBACK_IP_CHANGED: {
                putParcelable(bundle, new LinkProperties(nri.linkProperties));
                break;
            }
        }
        msg.what = notificationType;
        msg.setData(bundle);
        nri.handler.sendMessage(msg);
    }

    private static void putParcelable(Bundle bundle, Parcelable t) {
        bundle.putParcelable(t.getClass().getSimpleName(), t);
    }

    private boolean satisfies(DeviceNetwork network, NetworkRequestInfo nri) {
        return network.connected
                && nri.request.networkCapabilities.satisfiedByNetworkCapabilities(
                        capabilitiesOf(network));
    }

    // losses first, as processListenRequests; the slot reports no network that lingers, so a new id
    // is the old network's disconnect: lost, then the new one available
    private void rematchRequests(DeviceNetwork network) {
        for (NetworkRequestInfo nri : mRequests) {
            if (nri.netId != NETID_UNSET && (nri.netId != network.id || !satisfies(network, nri))) {
                callCallbackForRequest(nri, null, CALLBACK_LOST);
                nri.netId = NETID_UNSET;
            }
        }
        NetworkCapabilities capabilities = capabilitiesOf(network);
        LinkProperties linkProperties = linkPropertiesOf(network);
        for (NetworkRequestInfo nri : mRequests) {
            if (nri.netId == NETID_UNSET)
                continue;
            if (!capabilities.equals(nri.capabilities)) {
                nri.capabilities = capabilities;
                callCallbackForRequest(nri, network, CALLBACK_CAP_CHANGED);
            }
            if (!linkProperties.equals(nri.linkProperties)) {
                nri.linkProperties = linkProperties;
                callCallbackForRequest(nri, network, CALLBACK_IP_CHANGED);
            }
        }
        for (NetworkRequestInfo nri : mRequests) {
            if (nri.netId == NETID_UNSET && satisfies(network, nri)) {
                notifyNetworkAvailable(network, nri);
            }
        }
    }

    // ConnectivityService's capabilities of a network the device slot reports: a NetworkAgent's
    // of a plain network (Wi-Fi's ClientModeImpl, telephony's DataConnection) with
    // mixInCapabilities'
    private static NetworkCapabilities capabilitiesOf(DeviceNetwork network) {
        NetworkCapabilities nc = new NetworkCapabilities();
        nc.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        nc.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING);
        nc.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED);
        nc.addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND);
        nc.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED);
        if (network.validated)
            nc.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        if (!network.metered)
            nc.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        for (int transport = 0; transport < 32; transport++) {
            if ((network.transports & (1 << transport)) != 0
                    && NetworkCapabilities.isValidTransport(transport))
                nc.addTransportType(transport);
        }
        return nc;
    }

    private static LinkProperties linkPropertiesOf(DeviceNetwork network) {
        LinkProperties lp = new LinkProperties();
        if (!network.iface.isEmpty())
            lp.setInterfaceName(network.iface);
        return lp;
    }

    // the legacy type a NetworkAgent of the network's transport gives its NetworkInfo
    private static int legacyTypeOf(DeviceNetwork network) {
        if ((network.transports & (1 << NetworkCapabilities.TRANSPORT_VPN)) != 0)
            return TYPE_VPN;
        if ((network.transports & (1 << NetworkCapabilities.TRANSPORT_CELLULAR)) != 0)
            return TYPE_MOBILE;
        if ((network.transports & (1 << NetworkCapabilities.TRANSPORT_WIFI)) != 0)
            return TYPE_WIFI;
        if ((network.transports & (1 << NetworkCapabilities.TRANSPORT_ETHERNET)) != 0)
            return TYPE_ETHERNET;
        if ((network.transports & (1 << NetworkCapabilities.TRANSPORT_BLUETOOTH)) != 0)
            return TYPE_BLUETOOTH;
        return TYPE_NONE;
    }

    private static NetworkInfo networkInfoOf(DeviceNetwork network) {
        int type = legacyTypeOf(network);
        NetworkInfo info = new NetworkInfo(type, 0, getNetworkTypeName(type), "");
        info.setDetailedState(NetworkInfo.DetailedState.CONNECTED, null, null);
        info.setIsAvailable(true);
        return info;
    }

    private static boolean[] supportedTypes;

    /**
     * ConnectivityService's LegacyTypeTracker types: framework-res's networkAttributes, then
     * TYPE_VPN, then TYPE_ETHERNET, which ConnectivityService adds with an ethernet service and the
     * device slot reports as a wired network.
     */
    private static synchronized boolean isTypeSupported(int type) {
        if (supportedTypes == null) {
            supportedTypes = new boolean[MAX_NETWORK_TYPE + 1];
            String[] naStrings = Resources.getSystem().getStringArray(
                    com.android.internal.R.array.networkAttributes);
            for (String naString : naStrings) {
                try {
                    // NetworkConfig's: name, type, radio, priority, restoreTime, dependencyMet
                    int n = Integer.parseInt(naString.split(",")[1]);
                    if (n <= MAX_NETWORK_TYPE)
                        supportedTypes[n] = true;
                } catch (Exception e) {
                    // ignore it - leave the entry null
                }
            }
            supportedTypes[TYPE_VPN] = true;
            supportedTypes[TYPE_ETHERNET] = true;
        }
        return isNetworkTypeValid(type) && supportedTypes[type];
    }

    // getFilteredNetworkState's NetworkInfo
    private static NetworkInfo networkInfoOfType(DeviceNetwork network, int networkType) {
        if (!isTypeSupported(networkType)) {
            return null;
        }
        if (network.connected && legacyTypeOf(network) == networkType) {
            return networkInfoOf(network);
        }
        final NetworkInfo info = new NetworkInfo(networkType, 0,
                getNetworkTypeName(networkType), "");
        info.setDetailedState(NetworkInfo.DetailedState.DISCONNECTED, null, null);
        info.setIsAvailable(true);
        return info;
    }

    private static boolean isDevice(Network network, DeviceNetwork device) {
        return network != null && device.connected && network.netId == device.id;
    }

    private static DeviceNetwork readNetwork() {
        DeviceNetwork network = new DeviceNetwork();
        nativeGetNetwork(network);
        return network;
    }

    private void watch() {
        if (!mWatching) {
            mWatching = true;
            nativeWatch(mApp, this);
        }
    }

    /** @hide Context.registerReceiver's, for a filter with CONNECTIVITY_ACTION. */
    public void watchForReceivers() {
        synchronized (mCallbacks) {
            watch();
            if (mLastNetwork == null)
                mLastNetwork = readNetwork();
        }
    }

    // the device slot's delivery thread's, at each change of the network
    private void networkChanged() {
        synchronized (mCallbacks) {
            if (mEnded)
                return;
            DeviceNetwork network = readNetwork();
            rematchRequests(network);
            if (mLastNetwork != null) {
                sendLegacyNetworkBroadcasts(mLastNetwork, network);
                mLastNetwork = network;
            }
        }
    }

    // the device slot's delivery thread's, at the app's end
    private void appEnded() {
        synchronized (mCallbacks) {
            mEnded = true;
            mRequests.clear();
            if (mConnectivityThread != null)
                mConnectivityThread.quitSafely();
        }
    }

    /**
     * ConnectivityService's CONNECTIVITY_ACTION at a disconnect and a connect: the disconnect clears
     * the default request before the broadcast, so it always says no connectivity, and its inet
     * condition is 0. To the app's registered receivers only: no sticky intent (:=bug-tracker::ATL-199=:) and no
     * manifest receivers (:=general-todo::ATL-201=:).
     */
    private void sendLegacyNetworkBroadcasts(DeviceNetwork last, DeviceNetwork network) {
        boolean replaced = last.connected && network.connected && last.id != network.id;
        if (last.connected && (!network.connected || replaced)) {
            NetworkInfo info = networkInfoOf(last);
            info.setDetailedState(NetworkInfo.DetailedState.DISCONNECTED, null, null);
            Intent intent = new Intent(CONNECTIVITY_ACTION);
            intent.putExtra(EXTRA_NETWORK_INFO, info);
            intent.putExtra(EXTRA_NETWORK_TYPE, info.getType());
            intent.putExtra(EXTRA_NO_CONNECTIVITY, true);
            intent.putExtra(EXTRA_INET_CONDITION, 0);
            sendBroadcast(intent);
        }
        if (network.connected && (!last.connected || replaced)) {
            NetworkInfo info = networkInfoOf(network);
            Intent intent = new Intent(CONNECTIVITY_ACTION);
            intent.putExtra(EXTRA_NETWORK_INFO, info);
            intent.putExtra(EXTRA_NETWORK_TYPE, info.getType());
            intent.putExtra(EXTRA_INET_CONDITION, network.validated ? 100 : 0);
            sendBroadcast(intent);
        }
    }

    // to the receivers the app registered, on its main thread
    private void sendBroadcast(Intent intent) {
        Looper main = mApp.main_looper;
        if (main == null)
            return;
        new Handler(main).post(() -> {
            Context context = mApp.started ? mApp.getApplication() : null;
            if (context == null)
                return;
            for (Map.Entry<IntentFilter, BroadcastReceiver> entry : mApp.receivers.entrySet()) {
                if (entry.getKey().match(null, intent, false, TAG) >= 0)
                    entry.getValue().onReceive(context, intent);
            }
        });
    }
}
