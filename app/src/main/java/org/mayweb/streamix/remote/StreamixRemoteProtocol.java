package org.mayweb.streamix.remote;

public final class StreamixRemoteProtocol {

    public static final int VERSION = 1;
    public static final String SERVICE_TYPE = "_streamix._tcp.";

    public static final String TYPE_PING = "PING";
    public static final String TYPE_PAIR_BEGIN = "PAIR_BEGIN";
    public static final String TYPE_PAIR_CONFIRM = "PAIR_CONFIRM";
    public static final String TYPE_COMMAND = "COMMAND";
    public static final String TYPE_PLAY_MEDIA = "PLAY_MEDIA";
    public static final String TYPE_PLAY_LOCAL_DOWNLOAD = "PLAY_LOCAL_DOWNLOAD";

    /*
     * Premium local-LAN TV engine control.
     *
     * STATUS is read-only and never opens a confirmation dialog.
     * CONFIG always requires confirmation on the TV before it is persisted.
     */
    public static final String TYPE_TV_ENGINE_STATUS = "TV_ENGINE_STATUS";
    public static final String TYPE_TV_ENGINE_CONFIG = "TV_ENGINE_CONFIG";

    /*
     * Streaming add-ons on the TV, managed from the paired phone.
     *
     * The TV is the single source of truth for what it has installed. The
     * phone never keeps its own record of what it sent.
     *
     * LIST        read-only; the TV's current add-ons (never their URLs).
     * TRANSFER    asks the TV to install add-ons. The TV downloads and checks
     *             every manifest itself, then always asks the viewer to
     *             confirm on screen before anything is saved.
     * REMOVE      removes one add-on from the TV.
     * SET_ENABLED turns one add-on on or off on the TV.
     */
    public static final String TYPE_APP_INFO = "APP_INFO";
    public static final String TYPE_APP_UPDATE = "APP_UPDATE";
    public static final String TYPE_TV_ADDONS_LIST = "TV_ADDONS_LIST";
    public static final String TYPE_TV_ADDONS_TRANSFER = "TV_ADDONS_TRANSFER";
    public static final String TYPE_TV_ADDONS_REMOVE = "TV_ADDONS_REMOVE";
    public static final String TYPE_TV_ADDONS_SET_ENABLED = "TV_ADDONS_SET_ENABLED";

    /* Error messages the phone recognises (see TvAddonSync). */
    public static final String MSG_TV_NOT_READY =
            "Open Streamix on the TV to confirm this change.";
    public static final String MSG_TV_CONFIRM_TIMEOUT =
            "TV confirmation timed out.";

    public static final String COMMAND_UP = "NAV_UP";
    public static final String COMMAND_DOWN = "NAV_DOWN";
    public static final String COMMAND_LEFT = "NAV_LEFT";
    public static final String COMMAND_RIGHT = "NAV_RIGHT";
    public static final String COMMAND_OK = "NAV_OK";
    public static final String COMMAND_BACK = "BACK";
    public static final String COMMAND_HOME = "HOME";
    public static final String COMMAND_PLAY_PAUSE = "PLAY_PAUSE";
    public static final String COMMAND_REWIND = "REWIND";
    public static final String COMMAND_FORWARD = "FORWARD";
    public static final String COMMAND_PREVIOUS_EPISODE = "PREVIOUS_EPISODE";
    public static final String COMMAND_NEXT_EPISODE = "NEXT_EPISODE";

    public static final String STATUS_OK = "ok";
    public static final String STATUS_ERROR = "error";
    public static final String STATUS_PAIR_REQUIRED = "pair_required";
    public static final String STATUS_PAIRED = "paired";

    private StreamixRemoteProtocol() {
    }
}
