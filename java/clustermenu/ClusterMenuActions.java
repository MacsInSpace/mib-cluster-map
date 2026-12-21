package local.clustermap;

import de.audi.atip.hmi.event.EventDispatcher;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.RunnableEvent;
import de.audi.tghu.hmi.view.InitializationContext;
import de.audi.tghu.hmi.view.combi.ddp2.CombiAction;
import de.audi.tghu.hmi.view.combi.ddp2.CombiMenu;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/** Source selection is independent of the OEM view choice (model 40112). */
public final class ClusterMenuActions {
    private static final int PORT = 19824;
    private static final char AUDI = 'A', PHONE = 'P', QUERY = '?', UNAVAILABLE = '-';
    private static final Worker worker = new Worker();

    public static void addPhoneRow(CombiMenu menu) {
        menu.add(new Phone());
    }

    public static final class Map extends CombiAction {
        public void keyPressed(KeyEvent event, int line) {
            if (event.isConsumed()) return;
            super.keyPressed(event, line);
            // The OEM choice still selects Map (and can close the menu).
            if (event.isConsumed() && event.getKeyCode() == KeyEvent.INC_ROLLER_LEFT) {
                worker.select(AUDI);
            }
        }
    }

    public static final class Phone extends CombiAction {
        private Status subscription;
        private char source = UNAVAILABLE;

        Phone() {
            setText("AA/CP");
            setWidgetID(5);
            setChoiceIndex(-1);
            setEnabled(false);
        }

        public void connected(InitializationContext context) {
            super.connected(context);
            if (hmiService != null && subscription == null) {
                EventDispatcher dispatcher = hmiService.getEventDispatcher();
                if (dispatcher != null) {
                    subscription = new Status(this, dispatcher, UNAVAILABLE);
                    worker.watch(subscription);
                }
            }
        }

        public void disconnecting() {
            worker.unwatch(subscription);
            subscription = null;
            updateSource(UNAVAILABLE);
            super.disconnecting();
        }

        public void keyPressed(KeyEvent event, int line) {
            // CombiMenu has already checked the focused row and passed the
            // press here. Use the same widget-state gate as CombiAction.
            if (!event.isConsumed() && event.getKeyCode() == KeyEvent.INC_ROLLER_LEFT &&
                    hasState(STATE_ENABLED | STATE_ACTIVE)) {
                worker.select(PHONE);
                event.consume();
            }
        }

        private void updateSource(char observed) {
            if (source == observed) return;
            source = observed;
            // The OEM renderer displays a cursor, not a radio-button state.
            setText(observed == PHONE ? "AA/CP *" : "AA/CP");
            setEnabled(observed != UNAVAILABLE);
            setInvalid(true);
        }
    }

    private static final class Status implements Runnable {
        final Phone row;
        final EventDispatcher dispatcher;
        final Status subscription;
        final char source;

        Status(Phone row, EventDispatcher dispatcher, char source) {
            this.row = row;
            this.dispatcher = dispatcher;
            this.subscription = this;
            this.source = source;
        }

        Status(Status subscription, char source) {
            this.row = subscription.row;
            this.dispatcher = subscription.dispatcher;
            this.subscription = subscription;
            this.source = source;
        }

        public void run() {
            if (row.subscription == subscription) row.updateSource(source);
        }
    }

    // One exchange at a time across both factory screens. A selection made
    // just before the OEM closes the menu still reaches the player.
    private static final class Worker implements Runnable {
        private Status watching;
        private char pending;
        private Thread thread;

        synchronized void watch(Status subscription) {
            watching = subscription;
            if (thread == null) {
                thread = new Thread(this, "ClusterMapSource");
                thread.setDaemon(true);
                thread.start();
            }
            notifyAll();
        }

        synchronized void unwatch(Status subscription) {
            if (watching == subscription) watching = null;
            notifyAll();
        }

        synchronized void select(char target) {
            if (thread == null) return;
            pending = target;
            notifyAll();
        }

        public void run() {
            for (;;) {
                Status subscription;
                char request;
                synchronized (this) {
                    while (watching == null && pending == 0) pause(0);
                    subscription = watching;
                    request = pending == 0 ? QUERY : pending;
                    pending = 0;
                }

                char source = exchange(request);
                if (subscription != null) {
                    try {
                        subscription.dispatcher.postEvent(new RunnableEvent(new Status(subscription, source)));
                    } catch (RuntimeException ignored) {
                        // The terminal may be going away; never update the widget from here.
                    }
                }
                synchronized (this) {
                    if (pending == 0 && watching == subscription) pause(1500);
                }
            }
        }

        private void pause(long millis) {
            try {
                wait(millis);
            } catch (InterruptedException ignored) {
                // Recheck the menu and pending request.
            }
        }

        private char exchange(char request) {
            DatagramSocket socket = null;
            try {
                InetAddress loopback = InetAddress.getByName("127.0.0.1");
                socket = new DatagramSocket(0, loopback);
                socket.connect(loopback, PORT);
                socket.setSoTimeout(request == QUERY ? 2250 : 4500);
                byte[] command = new byte[] {(byte) request};
                socket.send(new DatagramPacket(command, command.length, loopback, PORT));
                byte[] response = new byte[2];
                DatagramPacket packet = new DatagramPacket(response, response.length);
                socket.receive(packet);
                if (packet.getLength() == 1 && (response[0] == AUDI || response[0] == PHONE)) {
                    return (char) response[0];
                }
            } catch (IOException ignored) {
                // There may be no running AA player.
            } catch (SecurityException ignored) {
                // Older J9 policies can disable local sockets.
            } finally {
                if (socket != null) socket.close();
            }
            return UNAVAILABLE;
        }
    }
}
