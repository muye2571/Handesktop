package android.hardware.bydauto.ac;

/** compileOnly stub */
public abstract class AbsBYDAutoAcListener {
    public void onAcStarted() {}
    public void onAcStoped() {}
    public void onAcCompressorModeChanged(int mode) {}
    public void onAcCycleModeChanged(int mode) {}
    public void onAcWindLevelChanged(int level) {}
    public void onAcVentilationStateChanged(int state) {}
    public void onAcCtrlModeChanged(int mode) {}
    public void onTemperatureChanged(int zone, int temp) {}
    public void onAcDefrostStateChanged(int zone, int state) {}
}
