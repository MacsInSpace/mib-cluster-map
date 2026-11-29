package de.audi.atip.hmi.model;

/* A stock listener that records what reaches it. */
public class Recorder implements ButtonListener {
    private final String name;

    public Recorder(String name) {
        this.name = name;
    }

    public void keyPressed(int id, int a, int b) {
        ButtonModel.LOG.append(name).append(":down(").append(id).append(") ");
    }

    public void keyReleased(int id, int a, int b) {
        ButtonModel.LOG.append(name).append(":up(").append(id).append(") ");
    }

    public void keyTyped(int id, int a, int b) {
        ButtonModel.LOG.append(name).append(":typed(").append(id).append(") ");
    }
}
