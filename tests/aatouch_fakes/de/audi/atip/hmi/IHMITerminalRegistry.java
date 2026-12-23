package de.audi.atip.hmi;

/* Test stand-in for the stock interface. */
public interface IHMITerminalRegistry {
    HMITerminal getTerminal(int terminalID);
}
