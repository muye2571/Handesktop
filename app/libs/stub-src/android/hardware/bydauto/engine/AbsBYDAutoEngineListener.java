package android.hardware.bydauto.engine;

/** compileOnly stub: 运行时由车机 framework 提供真实类 */
public abstract class AbsBYDAutoEngineListener {
    public void onEngineSpeedChanged(int speed) {}
    public void onEngineCoolantLevelChanged(int level) {}
    public void onOilLevelChanged(int level) {}
    public void onError(int code, String msg) {}
}
