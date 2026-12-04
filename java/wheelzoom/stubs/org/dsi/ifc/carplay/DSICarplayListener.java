package org.dsi.ifc.carplay;

/* Compile-time stand-in for the stock interface (never packaged): every
 * method of MU1425's org.dsi.ifc.carplay.DSICarplayListener. */
public interface DSICarplayListener extends org.dsi.ifc.base.DSIListener {
    void updateMode(Resource[] r, AppState[] a, int v);
    void responseModeChange(Resource[] r, AppState[] a, int v);
    void requestBTDeactivation(String s, int v);
    void updateDeviceInfo(DeviceInfo d, int v);
    void updateCallState(CallState[] c, int v);
    void updateTelephonyState(TelephonyState t, int v);
    void updateNowPlayingData(TrackData t, int v);
    void updatePlaybackState(PlaybackInfo p, int v);
    void updatePlayposition(int p, int v);
    void updateCoverArtUrl(org.dsi.ifc.global.ResourceLocator r, int v);
    void updateTextInputState(int s, int v);
    void duckAudio(int a, double d);
    void unduckAudio(int a);
    void oemAppSelected();
    void updateMainAudioType(int t, int v);
}
