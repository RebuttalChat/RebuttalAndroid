package uk.co.rebuttalchat.rebuttal.connect;

import androidx.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import uk.co.rebuttalchat.java.protocol.*;

/**
 * Helper to map actions to an outbound packet
 */
final class PacketMap {
    private PacketMap() {}

    @Nullable
    static V1CtsPacket toCtsPacket(@NotNull SessionAction action) {
        if (action instanceof SessionAction.SendMessage m) {
            List<UserId> tags = new ArrayList<>(m.mentionedUserIds());
            List<String> urls = m.linkUrls();
            String reqId = !m.reqId().isEmpty()
                    ? m.reqId()
                    : UUID.randomUUID().toString();
            V1SharedMessageEphemeral eph = V1SharedMessageEphemeral.builder(
                    m.text(),
                    urls,
                    tags,
                    m.attachments(),
                    m.replies()
            ).build();
            return V1CtsMessage.builder(m.roomId(), eph, reqId).build();
        }


        if (action instanceof SessionAction.EditMessage e) {
            return V1CtsUpdateMessage.builder(e.update()).build();
        }
        if (action instanceof SessionAction.DeleteMessage d) {
            return V1CtsRemoveMessage.builder(
                    new V1SharedMessageReference(d.roomId(), d.messageIdx())
            ).build();
        }
        if (action instanceof SessionAction.FetchMessageHistory f) {
            V1CtsGetMessages.Builder b = V1CtsGetMessages.builder(f.roomId());
            if (f.segment() != null) {
                b.segment(f.segment());
            }
            return b.build();
        }
        if (action instanceof SessionAction.CreateRoom cr) {
            return V1CtsCreateRoom.builder(cr.type(), cr.name(), cr.position()).build();
        }
        if (action instanceof SessionAction.RenameRoom rr) {
            return V1CtsUpdateRoom.builder(rr.roomId(), rr.newName(), rr.position()).build();
        }
        if (action instanceof SessionAction.DeleteRoom dr) {
            return V1CtsRemoveRoom.builder(dr.roomId()).build();
        }
        if (action instanceof SessionAction.RenameUser ru) {
            return V1CtsUpdateUser.builder(ru.userId(), ru.newName()).build();
        }
        if (action instanceof SessionAction.DeleteUser du) {
            return V1CtsRemoveUser.builder(du.withVengeance(), du.userId()).build();
        }
        if (action instanceof SessionAction.SetServerMute sm) {
            return V1CtsServerMute.builder(sm.userId(), sm.muted()).build();
        }
        if (action instanceof SessionAction.CreateGroup cg) {
            return V1CtsCreateGroup.builder(cg.groupName()).build();
        }
        if (action instanceof SessionAction.UpdateGroupPermissions ug) {
            return V1CtsUpdateGroup.builder(ug.groupName(), ug.changes()).build();
        }
        if (action instanceof SessionAction.DeleteGroup dg) {
            return V1CtsRemoveGroup.builder(dg.groupName()).build();
        }
        if (action instanceof SessionAction.SetUserGroup sug) {
            return V1CtsSetUserGroup.builder(sug.userId(), sug.groupName()).build();
        }
        if (action instanceof SessionAction.CreateInvite inv) {
            return V1CtsInvite.builder(inv.groupName()).build();
        }
        if (action instanceof SessionAction.SetAvatar sa) {
            return V1CtsSetAvatar.builder(sa.uploadPath()).build();
        }
        if (action instanceof SessionAction.SetServerImage si) {
            return V1CtsSetServerImage.builder(si.uploadPath()).build();
        }
        if (action instanceof SessionAction.SetServerName sn) {
            return V1CtsSetServerName.builder(sn.name()).build();
        }
        if (action instanceof SessionAction.SetServerMotd sm) {
            return V1CtsSetServerMotd.builder(sm.motd()).build();
        }
        if (action instanceof SessionAction.SetGravatarFallback gf) {
            return V1CtsSetGravatarFallback.builder(gf.fallback()).build();
        }
        if (action instanceof SessionAction.SetInfiniteSignup is) {
            return V1CtsSetInfiniteSignup.builder(is.defaultGroupName()).build();
        }
        if (action instanceof SessionAction.SetExternalAddress ea) {
            return V1CtsSetExternalAddress.builder(ea.domain(), ea.port()).build();
        }
        if (action instanceof SessionAction.SetPluginEnabled pe) {
            return V1CtsSetPluginEnabled.builder(pe.pluginName(), pe.enabled()).build();
        }
        if (action instanceof SessionAction.SetStorageBackend sb) {
            return V1CtsSetStorage.builder(sb.storage()).build();
        }
        if (action instanceof SessionAction.BeginTwoFactorSetup) {
            return V1CtsBeginTwoFactorSetup.builder().build();
        }
        if (action instanceof SessionAction.ConfirmTwoFactorSetup c) {
            return V1CtsConfirmTwoFactorSetup.builder(c.code()).build();
        }
        if (action instanceof SessionAction.DisableTwoFactor d) {
            return V1CtsDisableTwoFactor.builder(d.password(), d.code()).build();
        }
        if (action instanceof SessionAction.RevokeDevice r) {
            return V1CtsRevokeDevice.builder(r.connId()).build();
        }
        if (action instanceof SessionAction.ChangePassword cp) {
            V1CtsChangePassword.Builder b = V1CtsChangePassword.builder(cp.oldPassword(), cp.newPassword());
            if (cp.twoFactorCode() != null) {
                b.code(cp.twoFactorCode());
            }
            return b.build();
        }
        if (action instanceof SessionAction.DeleteAccount da) {
            V1CtsDeleteAccount.Builder b = V1CtsDeleteAccount.builder(da.password());
            if (da.twoFactorCode() != null) {
                b.code(da.twoFactorCode());
            }
            return b.build();
        }
        if (action instanceof SessionAction.UploadFile) {
            return null;
        }
        if (action instanceof SessionAction.ReactMessage rm) {
            return V1CtsMessageReact.builder(rm.ref(), rm.reaction()).build();
        }
        if (action instanceof SessionAction.MarkSeen ms) {
            return V1CtsSeen.builder(ms.ref()).build();
        }
        if (action instanceof SessionAction.SetPublicSeen ps) {
            return V1CtsPublicSeen.builder(ps.publicSeen()).build();
        }
        if (action instanceof SessionAction.CreatePrivateRoom cpr) {
            String reqId = (cpr.reqId() != null && !cpr.reqId().isEmpty())
                    ? cpr.reqId()
                    : UUID.randomUUID().toString();
            V1CtsCreatePrivateRoom.Builder b = V1CtsCreatePrivateRoom.builder(cpr.type(), cpr.members(), reqId);
            if (cpr.name() != null && !cpr.name().isEmpty()) {
                b.roomName(cpr.name());
            }
            return b.build();
        }
        if (action instanceof SessionAction.InvitePrivateRoom ipr) {
            return V1CtsInvitePrivateRoom.builder(ipr.roomId(), ipr.userIds()).build();
        }
        if (action instanceof SessionAction.LeavePrivateRoom lpr) {
            return V1CtsLeavePrivateRoom.builder(lpr.roomId(), lpr.userId()).build();
        }

        if (action instanceof SessionAction.ListUploads lu) {
            V1CtsListUploads.Builder b = V1CtsListUploads.builder();
            if (lu.targetUserId() != null) {
                b.userId(lu.targetUserId());
            }
            return b.build();
        }
        if (action instanceof SessionAction.DeleteUpload du) {
            V1CtsDeleteUpload.Builder b = V1CtsDeleteUpload.builder(du.path());
            if (du.targetUserId() != null) {
                b.userId(du.targetUserId());
            }
            return b.build();
        }
        if (action instanceof SessionAction.TriggerContextOption co) {
            return V1CtsContextOption.builder(co.context(), co.option(), co.targetValue()).build();
        }
        if (action instanceof SessionAction.SubmitWindowInput wi) {
            return V1CtsWindowInput.builder(wi.windowId(), wi.inputId(), wi.value(), wi.allInputs()).build();
        }
        if (action instanceof SessionAction.JoinRoom join) {
            return V1CtsJoinRoom.builder(join.roomId()).build();
        }
        if (action instanceof SessionAction.LeaveRoom){
            return new V1CtsLeaveRoom();
        }
        return null;
    }
}
