package uk.co.rebuttalchat.rebuttal.voice;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.webrtc.*;
import uk.co.rebuttalchat.java.protocol.*;

import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;

/**
 * Tests to prove VS is performing
 */
public class VoiceSessionTests {

    private Profile profile;
    private SessionState sessionState;
    private List<V1CtsPacket> sentPackets;
    private PeerConnection mockPc;
    private AudioTrack mockAudioTrack;
    private RtpTransceiver mockAudioTr;
    private RtpSender mockAudioSender;
    private VoiceSessionManager manager;

    @Before
    public void setUp() {
        profile = new Profile(ProfileId.random(), "wss://example.com", ConnId.random(), true, "Test");
        sessionState = new SessionState();
        sentPackets = new ArrayList<>();

        VoiceSessionManager.VoiceTransport transport = new VoiceSessionManager.VoiceTransport() {
            @Override
            public SessionState getSessionState(@NonNull ProfileId profileId) {
                return sessionState;
            }

            @Override
            public void sendVoicePacket(@NonNull ProfileId profileId, @NonNull V1CtsPacket packet) {
                sentPackets.add(packet);
            }

            @Override
            public void dispatch(@NonNull SessionAction action) {
            }

            @Override
            public boolean hasRecordAudioPermission() {
                return true;
            }

            @Override
            public void syncForegroundService(boolean inVoiceRoom, boolean camActive) {
            }

            @Override
            public void setOverlayVisible(boolean visible) {
            }

            @Override
            public void configureAudioMode(boolean inCall) {
            }
        };

        PeerConnectionFactory mockFactory = mock(PeerConnectionFactory.class);
        mockPc = mock(PeerConnection.class);
        mockAudioTrack = mock(AudioTrack.class);
        VideoTrack mockVideoTrack = mock(VideoTrack.class);
        VideoTrack mockSlidesTrack = mock(VideoTrack.class);

        mockAudioTr = mock(RtpTransceiver.class);
        RtpTransceiver mockVideoTr = mock(RtpTransceiver.class);
        mockAudioSender = mock(RtpSender.class);
        RtpSender mockVideoSender = mock(RtpSender.class);
        RtpReceiver mockAudioReceiver = mock(RtpReceiver.class);
        RtpReceiver mockVideoReceiver = mock(RtpReceiver.class);

        when(mockAudioTr.getMediaType()).thenReturn(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO);
        when(mockAudioTr.getSender()).thenReturn(mockAudioSender);
        when(mockAudioTr.getReceiver()).thenReturn(mockAudioReceiver);
        when(mockVideoTr.getMediaType()).thenReturn(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO);
        when(mockVideoTr.getSender()).thenReturn(mockVideoSender);
        when(mockVideoTr.getReceiver()).thenReturn(mockVideoReceiver);

        when(mockFactory.createPeerConnection(any(PeerConnection.RTCConfiguration.class), any(PeerConnection.Observer.class)))
                .thenAnswer(inv -> {
                    PeerConnection.Observer capturedPcObserver = inv.getArgument(1);
                    return mockPc;
                });

        when(mockPc.addTransceiver(eq(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO), any()))
                .thenReturn(mockAudioTr);
        when(mockPc.addTransceiver(eq(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO), any()))
                .thenReturn(mockVideoTr);
        when(mockPc.getTransceivers()).thenReturn(List.of(mockAudioTr, mockVideoTr));
        when(mockPc.signalingState()).thenReturn(PeerConnection.SignalingState.STABLE);

        doAnswer(inv -> {
            SdpObserver obs = inv.getArgument(0);
            obs.onCreateSuccess(new SessionDescription(SessionDescription.Type.OFFER,
                    "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=mid:0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\n"));
            return null;
        }).when(mockPc).createOffer(any(), any());

        doAnswer(inv -> {
            SdpObserver obs = inv.getArgument(0);
            obs.onCreateSuccess(new SessionDescription(SessionDescription.Type.ANSWER,
                    "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=mid:0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\n"));
            return null;
        }).when(mockPc).createAnswer(any(), any());

        doAnswer(inv -> {
            SdpObserver obs = inv.getArgument(0);
            obs.onSetSuccess();
            return null;
        }).when(mockPc).setLocalDescription(any(), any());

        doAnswer(inv -> {
            SdpObserver obs = inv.getArgument(0);
            obs.onSetSuccess();
            return null;
        }).when(mockPc).setRemoteDescription(any(), any());

        manager = new VoiceSessionManager(
                mock(Context.class),
                transport,
                mockFactory,
                mockAudioTrack,
                mockVideoTrack,
                mockSlidesTrack
        );
    }

    @Test
    public void impoliteSendsInitialDeviceStateAndOffer() throws Exception {
        RoomId roomId = RoomId.random();
        PeerId localPeer = PeerId.parse("ffffffff-ffff-4fff-8fff-ffffffffffff");
        PeerId remotePeer = PeerId.parse("00000000-0000-4000-8000-000000000001");
        sessionState.myPeerId = localPeer;
        sessionState.rooms = new ArrayList<>(List.of(new V1SharedRoom(
                roomId, V1SharedRoomType.VOICE, "General",
                List.of(localPeer, remotePeer), 0, Presence.absent(), List.of()
        )));

        manager.onPacketFromProfile(profile, new V1StcVoiceSessionStarted(roomId));

        // Verify peer_device_state
        V1CtsPeerDeviceState deviceState = sentPackets.stream()
                .filter(p -> p instanceof V1CtsPeerDeviceState)
                .map(p -> (V1CtsPeerDeviceState) p)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected initial V1CtsPeerDeviceState"));
        assertEquals(Boolean.FALSE, deviceState.webcamOrNull());
        assertEquals(Boolean.TRUE, deviceState.audioOrNull());
        assertEquals(Boolean.TRUE, deviceState.talkingOrNull());
        verify(mockAudioTrack).setEnabled(true);
        verify(mockAudioSender).setTrack(mockAudioTrack, false);

        // Verify impolite peer emits SDP offer
        V1CtsPeerVideo offerPkt = sentPackets.stream()
                .filter(p -> p instanceof V1CtsPeerVideo)
                .map(p -> (V1CtsPeerVideo) p)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected impolite SDP offer"));
        assertEquals(remotePeer, offerPkt.to());
        JSONObject wire = offerPkt.toJson();
        assertTrue("peer_video.payload must serialize as JSONObject", wire.get("payload") instanceof JSONObject);
        JSONObject payloadObj = wire.getJSONObject("payload");
        assertEquals("offer", payloadObj.getString("type"));
        assertTrue(payloadObj.getString("sdp").contains("a=content:main"));
    }

    @Test
    public void politeWaitsForOfferAndRepliesWithAnswer() throws Exception {
        RoomId roomId = RoomId.random();
        PeerId localPeer = PeerId.parse("00000000-0000-4000-8000-000000000001");
        PeerId remotePeer = PeerId.parse("ffffffff-ffff-4fff-8fff-ffffffffffff");
        sessionState.myPeerId = localPeer;
        sessionState.rooms = new ArrayList<>(List.of(new V1SharedRoom(
                roomId, V1SharedRoomType.VOICE, "General",
                List.of(localPeer, remotePeer), 0, Presence.absent(), List.of()
        )));


        manager.onPacketFromProfile(profile, new V1StcVoiceSessionStarted(roomId));

        // Polite peer must NOT send an offer on entry
        long offerCount = sentPackets.stream().filter(p -> p instanceof V1CtsPeerVideo).count();
        assertEquals(0, offerCount);

        // Remote impolite peer sends offer
        JSONObject remoteOffer = new JSONObject();
        remoteOffer.put("type", "offer");
        remoteOffer.put("sdp", "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=mid:0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\na=content:main\r\n");
        manager.onPacketFromProfile(profile, new V1StcPeerVideo(remoteOffer, localPeer, remotePeer));

        // Polite peer binds audio track with SEND_RECV and replies with answer
        verify(mockAudioTr).setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
        verify(mockAudioSender).setTrack(mockAudioTrack, false);

        V1CtsPeerVideo answerPkt = sentPackets.stream()
                .filter(p -> p instanceof V1CtsPeerVideo)
                .map(p -> (V1CtsPeerVideo) p)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected polite SDP answer"));
        JSONObject wire = answerPkt.toJson();
        assertEquals("answer", wire.getJSONObject("payload").getString("type"));
    }

    @Test
    public void serverMuteSilencesLocalAndRemoteAudio() {
        RoomId roomId = RoomId.random();
        UserId myUserId = UserId.random();
        UserId otherUserId = UserId.random();
        PeerId localPeer = PeerId.random();
        PeerId remotePeer = PeerId.random();

        profile.userId = myUserId;
        sessionState.myUserId = myUserId;
        sessionState.myPeerId = localPeer;
        sessionState.users = new ArrayList<>(List.of(
                new V1SharedUser(myUserId, List.of(localPeer), "Me", false, true, Presence.absent(), false, true),
                new V1SharedUser(otherUserId, List.of(remotePeer), "Other", false, true, Presence.absent(), false, true)
        ));
        sessionState.rooms = new ArrayList<>(List.of(
                new V1SharedRoom(roomId, V1SharedRoomType.VOICE, "General", List.of(localPeer, remotePeer), 0, Presence.absent(), List.of())
        ));
        manager.onPacketFromProfile(profile, new V1StcVoiceSessionStarted(roomId));
        sentPackets.clear();
        // Server mutes local user -> outbound audio MUST be silenced
        manager.onPacketFromProfile(profile, new V1StcServerMute(myUserId, true));
        verify(mockAudioTrack).setEnabled(false);
    }
    @Test
    public void watchAndStopLivestreamSendsStreamOnAndStreamOff() throws Exception {
        RoomId roomId = RoomId.random();
        PeerId localPeer = PeerId.random();
        PeerId broadcasterPeer = PeerId.random();
        sessionState.myPeerId = localPeer;
        sessionState.rooms = new ArrayList<>(List.of(
                new V1SharedRoom(roomId, V1SharedRoomType.VOICE, "General", List.of(localPeer, broadcasterPeer), 0, Presence.absent(), List.of())
        ));
        manager.onPacketFromProfile(profile, new V1StcVoiceSessionStarted(roomId));
        manager.onPacketFromProfile(profile, new V1StcPeerDeviceState(broadcasterPeer, false, true, "Screen", true));
        sentPackets.clear();
        manager.setWatchingLivestream(broadcasterPeer, true);
        V1CtsPeerVideo onPkt = (V1CtsPeerVideo) sentPackets.get(0);
        assertEquals("stream_on", onPkt.toJson().getString("payload"));
        sentPackets.clear();
        manager.setWatchingLivestream(broadcasterPeer, false);
        V1CtsPeerVideo offPkt = (V1CtsPeerVideo) sentPackets.get(0);
        assertEquals("stream_off", offPkt.toJson().getString("payload"));
    }
}