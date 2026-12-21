/* Host test using the two generated factory methods and stock MU1425 widgets. */
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.event.EventDispatcher;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.RunnableEvent;
import de.audi.atip.hmi.modelaccess.ChoiceModelGUI;
import de.audi.atip.log.LogChannel;
import de.audi.tghu.combi.hmi.CombiScreenFactory;
import de.audi.tghu.hmi.view.AbstractWidget;
import de.audi.tghu.hmi.view.InitializationContext;
import de.audi.tghu.hmi.view.combi.ddp2.CombiAction;
import de.audi.tghu.hmi.view.combi.ddp2.CombiMenu;
import de.audi.tghu.hmi.view.combi.ddp2.CombiUtil;
import de.audi.tghu.hmi.view.combi.ddp2.HMITerminalImplClusterWin;
import java.lang.reflect.Proxy;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import local.clustermap.ClusterMenuActions;

public final class ClusterMenuTest {
    public static void main(String[] args) throws Exception {
        CombiUtil.setLogChannel(new LogChannel() {
            public void log(int level, String message, Object a, Object b, Object c, Object d,
                            long x, long y, long z, int flags, Throwable error) {}

            public void log(int level, int message, Object a, Object b, Object c, Object d,
                            long x, long y, long z, int flags, Throwable error) {}
        });
        var standard = checkMenu((AbstractWidget) CombiScreenFactory.kombiNavMenu(null), List.of(0, 2, 5, 1));
        checkMenu((AbstractWidget) CombiScreenFactory.kombiNavMenuActiveRG(null), List.of(1, 2, 5, 4, 3));
        System.out.println("PASS: both K3663 menus preserve stock choices and put AA/CP after Map");
        if (List.of(args).contains("--ipc")) checkIpc(standard.get(1), standard.get(2));
    }

    private static List<CombiAction> checkMenu(AbstractWidget screen, List<Integer> expectedIds) throws Exception {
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
        require(ids.equals(expectedIds), "Unexpected widget order: " + ids);
        CombiAction map = actions.get(1);
        require(map instanceof ClusterMenuActions.Map && map.getModelID() == 40112,
                "The Map row lost its OEM model or source handler");
        require((int) field(map, "choiceIndex") == 2 && (int) field(map, "textID") == 190783,
                "The OEM Map choice or translation changed");
        CombiAction row = actions.get(2);
        require(row.getWidgetID() == 5 && row.getModelID() == 0 &&
                row.isVisible() && !row.isEnabled(0), "Expected an unbound, visible, disabled row");
        require("AA/CP".equals(field(row, "text")), "Unexpected row label");
        row.setActive(true);
        KeyEvent confirm = confirm();
        row.keyPressed(confirm, 0);
        row.keyReleased(confirm, 0);
        require(!confirm.isConsumed(), "Disabled row handled OK");
        return actions;
    }

    private static void checkIpc(CombiAction map, CombiAction row) throws Exception {
        var events = new LinkedBlockingQueue<RunnableEvent>();
        EventDispatcher dispatcher = (EventDispatcher) Proxy.newProxyInstance(
                ClusterMenuTest.class.getClassLoader(), new Class<?>[] {EventDispatcher.class},
                (proxy, method, args) -> { events.add((RunnableEvent) args[0]); return null; });
        AbstractWidget.hmiService = (HMIService) Proxy.newProxyInstance(
                ClusterMenuTest.class.getClassLoader(), new Class<?>[] {HMIService.class},
                (proxy, method, args) -> dispatcher);
        try (var player = new DatagramSocket(19824, InetAddress.getByName("127.0.0.1"))) {
            player.setSoTimeout(5000);
            var terminal = new HMITerminalImplClusterWin(7, 0, 0, 0, null, null);
            row.connected(new InitializationContext(terminal));
            reply(player, '?', 'A');
            dispatch(events);
            require(row.isEnabled(0), "Known Audi route should make the phone row available");

            KeyEvent phone = confirm();
            row.keyPressed(phone, 0);
            require(phone.isConsumed() && "AA/CP".equals(field(row, "text")), "Selected phone before readback");
            reply(player, 'P', 'P');
            dispatch(events);
            require("AA/CP *".equals(field(row, "text")), "Missing confirmed phone state");

            map.setActive(true);
            map.setEnabled(true);
            map.setTerminal(terminal);
            var selected = new ArrayList<Integer>();
            map.setModel((ChoiceModelGUI) Proxy.newProxyInstance(ClusterMenuTest.class.getClassLoader(),
                    new Class<?>[] {ChoiceModelGUI.class}, (proxy, method, args) -> {
                        if ("getModelType".equals(method.getName())) return 2;
                        if ("itemSelected".equals(method.getName())) {
                            selected.add((Integer) args[0]);
                            row.disconnecting(); // the OEM action can close the menu
                        }
                        return null;
                    }));
            KeyEvent audi = confirm();
            map.keyPressed(audi, 0);
            require(audi.isConsumed() && selected.equals(List.of(2)),
                    "Map skipped its OEM action: consumed=" + audi.isConsumed() + ", selected=" + selected);
            reply(player, 'A', 'A');
            require(!row.isEnabled(0) && "AA/CP".equals(field(row, "text")), "Closed row stayed active");

            row.connected(new InitializationContext(terminal));
            reply(player, '?', 'A');
            dispatch(events);
            row.keyPressed(confirm(), 0);
            reply(player, 'P', '-');
            dispatch(events);
            require(!row.isEnabled(0) && "AA/CP".equals(field(row, "text")), "Unconfirmed route was marked active");
            row.disconnecting();
        } finally {
            AbstractWidget.hmiService = null;
        }
        System.out.println("PASS: AA/CP and OEM Map send selections; only observed phone video is marked active");
    }

    private static void reply(DatagramSocket socket, char request, char response) throws Exception {
        var packet = new DatagramPacket(new byte[2], 2);
        socket.receive(packet);
        require(packet.getLength() == 1 && packet.getData()[0] == request, "Unexpected player command");
        socket.send(new DatagramPacket(new byte[] {(byte) response}, 1, packet.getSocketAddress()));
    }

    private static void dispatch(LinkedBlockingQueue<RunnableEvent> queue) throws Exception {
        var event = queue.poll(5, TimeUnit.SECONDS);
        require(event != null, "Missing HMI status event");
        event.dispatch();
    }

    private static Object field(CombiAction row, String name) throws Exception {
        var field = CombiAction.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(row);
    }

    private static KeyEvent confirm() {
        return new KeyEvent(null, KeyEvent.KEY_PRESSED, KeyEvent.INC_ROLLER_LEFT, 0);
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
