package uk.co.rebuttalchat.rebuttal.voice;

import androidx.annotation.Nullable;

import org.webrtc.AudioTrack;
import org.webrtc.VideoTrack;

import uk.co.rebuttalchat.java.protocol.PeerId;

public class PeerMediaState {
    public final PeerId peerId;
    public boolean webcam = false;
    public boolean audio = false;
    @Nullable
    public String livestream = null;
    public boolean talking = false;
    public boolean watchingLivestream = false;
    @Nullable public VideoTrack mainVideoTrack;
    @Nullable public VideoTrack slidesVideoTrack;
    @Nullable public AudioTrack remoteAudioTrack;

    PeerMediaState(PeerId peerId) {
        this.peerId = peerId;
    }
}
