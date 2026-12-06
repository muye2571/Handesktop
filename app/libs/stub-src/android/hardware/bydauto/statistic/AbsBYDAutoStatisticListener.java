package android.hardware.bydauto.statistic;

/** compileOnly stub */
public abstract class AbsBYDAutoStatisticListener {
    public void onElecPercentageChanged(double value) {}
    public void onFuelPercentageChanged(int value) {}
    public void onDrivingTimeChanged(double hours) {}
    public void onElecDrivingRangeChanged(int km) {}
    public void onFuelDrivingRangeChanged(int km) {}
    public void onWaterTemperatureChanged(int value) {}
    public void onTotalMileageValueChanged(int value) {}
}
