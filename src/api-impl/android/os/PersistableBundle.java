package android.os;

public class PersistableBundle extends BaseBundle {

	public PersistableBundle() {}

	public PersistableBundle(PersistableBundle bundle) {
		mMap.putAll(bundle.mMap);
	}

	@Override
	public synchronized String toString() {
		return "PersistableBundle[" + mMap.toString() + "]";
	}
}
