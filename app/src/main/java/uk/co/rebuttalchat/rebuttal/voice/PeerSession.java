package uk.co.rebuttalchat.rebuttal.voice;

import org.webrtc.IceCandidate;
import org.webrtc.PeerConnection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import uk.co.rebuttalchat.java.protocol.PeerId;

public class PeerSession {
    final PeerId remotePeerId;
    final boolean isImpolite;
    final PeerConnection pc;
    final List<IceCandidate> pendingIce = new ArrayList<>();
    final Map<String, String> midToRole = new ConcurrentHashMap<>();
    boolean remoteDescriptionSet = false;
    boolean makingOffer = false;

    PeerSession(PeerId remotePeerId, boolean isImpolite, PeerConnection pc) {
        this.remotePeerId = remotePeerId;
        this.isImpolite = isImpolite;
        this.pc = pc;
    }
}
