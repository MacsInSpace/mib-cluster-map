package de.audi.atip.hmi;

import de.audi.atip.hmi.model.BufferedButtonModel;
import de.audi.atip.hmi.model.ButtonModel;

/* Stand-in: hands out one model per id, as the stock service does. The voice
 * key comes back as a BufferedButtonModel to cover the unwrapping. */
public class IHMIServiceApp {
    public final java.util.Map<Integer, Object> models = new java.util.HashMap<>();

    public synchronized Object getButtonModel(int id) {
        Object m = models.get(id);
        if (m == null) {
            m = id == 140001 ? new BufferedButtonModel(id) : new ButtonModel(id);
            models.put(id, m);
        }
        return m;
    }
}
