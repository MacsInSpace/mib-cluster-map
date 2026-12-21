/* Host test using the two generated factory methods and stock MU1425 widgets. */
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.log.LogChannel;
import de.audi.tghu.combi.hmi.CombiScreenFactory;
import de.audi.tghu.hmi.view.AbstractWidget;
import de.audi.tghu.hmi.view.combi.ddp2.CombiAction;
import de.audi.tghu.hmi.view.combi.ddp2.CombiMenu;
import de.audi.tghu.hmi.view.combi.ddp2.CombiUtil;
import java.util.ArrayList;
import java.util.List;

public final class ClusterMenuTest {
    public static void main(String[] args) throws Exception {
        CombiUtil.setLogChannel(new LogChannel() {
            public void log(int level, String message, Object a, Object b, Object c, Object d,
                            long x, long y, long z, int flags, Throwable error) {}

            public void log(int level, int message, Object a, Object b, Object c, Object d,
                            long x, long y, long z, int flags, Throwable error) {}
        });
        checkMenu((AbstractWidget) CombiScreenFactory.kombiNavMenu(null), List.of(0, 2, 1));
        checkMenu((AbstractWidget) CombiScreenFactory.kombiNavMenuActiveRG(null), List.of(1, 2, 4, 3));
        System.out.println("PASS: both K3663 menus preserve stock rows and append a disabled projection row");
    }

    private static void checkMenu(AbstractWidget screen, List<Integer> stockIds) throws Exception {
        AbstractWidget controller = (AbstractWidget) screen.getChildren().get(0);
        CombiMenu menu = null;
        for (Object child : controller.getChildren()) {
            if (child instanceof CombiMenu) {
                menu = (CombiMenu) child;
                break;
            }
        }
        require(menu != null && menu.getModelID() == 40112, "Missing factory menu");
        List<CombiAction> actions = new ArrayList<>();
        for (Object child : menu.getChildren()) {
            if (child instanceof CombiAction) {
                actions.add((CombiAction) child);
            }
        }
        List<Integer> ids = actions.stream().map(CombiAction::getWidgetID).toList();
        require(ids.size() == stockIds.size() + 1 &&
                ids.subList(0, stockIds.size()).equals(stockIds), "Stock widget order changed: " + ids);
        CombiAction row = actions.get(stockIds.size());
        require(row.getWidgetID() == 5 && row.getModelID() == 0 &&
                row.isVisible() && !row.isEnabled(0), "Expected an unbound, visible, disabled row");
        var text = CombiAction.class.getDeclaredField("text");
        text.setAccessible(true);
        require("Android Auto / CarPlay".equals(text.get(row)), "Unexpected row label");

        KeyEvent confirm = new KeyEvent(null, KeyEvent.KEY_PRESSED, KeyEvent.INC_MENU_ENTER, 0);
        row.setFocused(true);
        row.keyPressed(confirm, 0);
        row.keyReleased(confirm, 0);
        require(!confirm.isConsumed(), "Disabled row handled OK");
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
