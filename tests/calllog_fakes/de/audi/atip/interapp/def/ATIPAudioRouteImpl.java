package de.audi.atip.interapp.def;
public class ATIPAudioRouteImpl implements de.audi.atip.interapp.audio.ATIPAudioRoute {
    public int routingInput, routingOutput, routeStatus;
    public ATIPAudioRouteImpl(int in, int out, int st) { routingInput = in; routingOutput = out; routeStatus = st; }
    public int getRoutingInput() { return routingInput; }
    public int getRoutingOutput() { return routingOutput; }
    public int getRouteStatus() { return routeStatus; }
}
