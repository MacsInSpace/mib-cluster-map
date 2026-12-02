package de.audi.atip.audio;
/* The four read calls CallLog's audio check makes on the stock service. */
public interface HMIAudioService {
    int getActiveConnection(int terminal);
    int getActiveEntertainmentConnection(int terminal);
    int getStatus(int connection);
    boolean isActive(int connection);
}
