package vn.crewlink.platform;

/** Tác vụ tham gia transaction chung của crew upgrade. */
public interface UpgradeTask {
	String name();
	int upgrade();
}
