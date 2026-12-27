package org.mayweb.streamix.remote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.HashSet;

public final class StreamixRemoteDiscovery {

    public interface Listener {
        void onDeviceFound(StreamixRemoteDevice device);
        void onDeviceLost(String serviceName);
        void onDiscoveryError(String message);
    }

    private final Context context;
    private final NsdManager nsdManager;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<NsdServiceInfo>();
    private final HashSet<String> queuedNames = new HashSet<String>();

    private boolean started = false;
    private boolean resolving = false;

    public StreamixRemoteDiscovery(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.nsdManager = (NsdManager) this.context.getSystemService(Context.NSD_SERVICE);
    }

    public void start() {
        if (started) {
            return;
        }
        if (nsdManager == null) {
            notifyError("Network discovery is not available on this device.");
            return;
        }

        started = true;
        try {
            nsdManager.discoverServices(
                    StreamixRemoteProtocol.SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD,
                    discoveryListener
            );
        } catch (Exception error) {
            started = false;
            notifyError(error.getMessage() == null
                    ? "Unable to start TV discovery."
                    : error.getMessage());
        }
    }

    public void stop() {
        if (!started || nsdManager == null) {
            return;
        }
        started = false;
        resolveQueue.clear();
        queuedNames.clear();
        resolving = false;
        try {
            nsdManager.stopServiceDiscovery(discoveryListener);
        } catch (Exception ignored) {
        }
    }

    private final NsdManager.DiscoveryListener discoveryListener =
            new NsdManager.DiscoveryListener() {
                @Override
                public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                    started = false;
                    notifyError("TV discovery failed to start (" + errorCode + ").");
                }

                @Override
                public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                }

                @Override
                public void onDiscoveryStarted(String serviceType) {
                }

                @Override
                public void onDiscoveryStopped(String serviceType) {
                }

                @Override
                public void onServiceFound(NsdServiceInfo serviceInfo) {
                    if (!started || serviceInfo == null) {
                        return;
                    }
                    String serviceType = serviceInfo.getServiceType();
                    if (serviceType == null
                            || !serviceType.toLowerCase().contains("_streamix._tcp")) {
                        return;
                    }
                    enqueueResolve(serviceInfo);
                }

                @Override
                public void onServiceLost(NsdServiceInfo serviceInfo) {
                    if (listener == null || serviceInfo == null) {
                        return;
                    }
                    final String name = serviceInfo.getServiceName();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            listener.onDeviceLost(name == null ? "" : name);
                        }
                    });
                }
            };

    private synchronized void enqueueResolve(NsdServiceInfo info) {
        if (!started || info == null) {
            return;
        }
        String name = info.getServiceName();
        String key = name == null ? info.toString() : name;
        if (queuedNames.contains(key)) {
            return;
        }
        queuedNames.add(key);
        resolveQueue.offer(info);
        resolveNext();
    }

    private synchronized void resolveNext() {
        if (!started || resolving || nsdManager == null) {
            return;
        }
        final NsdServiceInfo info = resolveQueue.poll();
        if (info == null) {
            return;
        }
        resolving = true;

        try {
            nsdManager.resolveService(info, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    finishResolve(serviceInfo);
                }

                @Override
                public void onServiceResolved(NsdServiceInfo serviceInfo) {
                    if (started && serviceInfo != null) {
                        InetAddress address = serviceInfo.getHost();
                        int port = serviceInfo.getPort();
                        if (address != null && port > 0) {
                            final StreamixRemoteDevice device = new StreamixRemoteDevice();
                            device.serviceName = safe(serviceInfo.getServiceName());
                            device.displayName = device.serviceName.isEmpty()
                                    ? "Streamix TV"
                                    : device.serviceName;
                            device.host = address.getHostAddress();
                            device.port = port;
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (listener != null && started) {
                                        listener.onDeviceFound(device);
                                    }
                                }
                            });
                        }
                    }
                    finishResolve(serviceInfo);
                }
            });
        } catch (Exception error) {
            finishResolve(info);
        }
    }

    private synchronized void finishResolve(NsdServiceInfo serviceInfo) {
        String name = serviceInfo == null ? "" : safe(serviceInfo.getServiceName());
        if (!name.isEmpty()) {
            queuedNames.remove(name);
        }
        resolving = false;
        resolveNext();
    }

    private void notifyError(final String message) {
        if (listener == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onDiscoveryError(message == null ? "TV discovery failed." : message);
            }
        });
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
