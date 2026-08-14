package com.kolya.mail;

import com.jacob.activeX.ActiveXComponent;
import com.jacob.com.ComThread;
import com.jacob.com.Dispatch;
import com.jacob.com.Variant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * MailChannel backed by JACOB (Java-COM Bridge) driving a locally running Outlook
 * client via its COM Automation object model. Windows + Outlook only -- this class is
 * excluded from the test classpath (see pom.xml surefire config) because JACOB's
 * static initializer calls System.exit() on non-Windows JVMs, and is only ever
 * instantiated when config's mail.channel is "outlook".
 *
 * Not covered by mvn test: verified manually against a real Outlook profile (see
 * README's live-demo runbook).
 */
public class OutlookMailChannel implements MailChannel {

    private static final Logger log = LoggerFactory.getLogger(OutlookMailChannel.class);

    private static final int OL_FOLDER_INBOX = 6;
    // MAPI property tag for the RFC Message-ID header, used as an idempotency fallback
    // when EntryID alone isn't enough to correlate across mailbox moves.
    private static final String PR_INTERNET_MESSAGE_ID =
            "http://schemas.microsoft.com/mapi/proptag/0x1035001E";

    private final String folderName;
    private final ActiveXComponent outlookApp;
    private final Dispatch namespace;

    /**
     * @param nativeLibraryDir directory containing the JACOB native DLL (e.g. the
     *                         target/natives produced by maven-dependency-plugin at
     *                         package time, sitting next to the fat jar)
     * @param folderName       "Inbox" for the default folder, otherwise a folder name
     *                         directly under Inbox
     */
    public OutlookMailChannel(File nativeLibraryDir, String folderName) {
        loadNativeLibrary(nativeLibraryDir);
        this.folderName = folderName;

        ComThread.InitSTA();
        this.outlookApp = new ActiveXComponent("Outlook.Application");
        this.namespace = outlookApp.invoke("GetNamespace", new Variant("MAPI")).toDispatch();
    }

    /** Loads jacob-<version>-{x64,x86}.dll explicitly rather than relying on java.library.path. */
    private void loadNativeLibrary(File nativeLibraryDir) {
        boolean is64Bit = "64".equals(System.getProperty("sun.arch.data.model"));
        String dllName = "jacob-1.20-" + (is64Bit ? "x64" : "x86") + ".dll";
        File dll = new File(nativeLibraryDir, dllName);
        System.load(dll.getAbsolutePath());
    }

    private Dispatch resolveFolder() {
        Dispatch inbox = Dispatch.call(namespace, "GetDefaultFolder", new Variant(OL_FOLDER_INBOX)).toDispatch();
        if ("Inbox".equals(folderName)) {
            return inbox;
        }
        Dispatch subFolders = Dispatch.get(inbox, "Folders").toDispatch();
        return Dispatch.call(subFolders, "Item", new Variant(folderName)).toDispatch();
    }

    @Override
    public List<Msg> fetchUnread() {
        List<Msg> unread = new ArrayList<>();
        try {
            Dispatch folder = resolveFolder();
            Dispatch items = Dispatch.get(folder, "Items").toDispatch();
            Dispatch unreadItems = Dispatch.call(items, "Restrict", "[Unread] = true").toDispatch();
            int count = Dispatch.get(unreadItems, "Count").getInt();

            for (int i = 1; i <= count; i++) {
                Dispatch item = Dispatch.call(unreadItems, "Item", new Variant(i)).toDispatch();
                unread.add(toMsg(item));
            }
        } catch (RuntimeException e) {
            // JACOB/COM errors surface as ComFailException (a RuntimeException). A single
            // failed poll must never crash the process -- log and return whatever was
            // gathered so far (possibly empty) so the outer poll loop simply continues.
            log.warn("event=com_error operation=fetchUnread reason={}", e.getMessage());
        }
        return unread;
    }

    private Msg toMsg(Dispatch item) {
        String entryId = Dispatch.get(item, "EntryID").getString();
        String subject = Dispatch.get(item, "Subject").getString();
        String body = Dispatch.get(item, "Body").getString();
        String from = Dispatch.get(item, "SenderEmailAddress").getString();
        String receivedAtIso = Dispatch.get(item, "ReceivedTime").toString();
        String messageId = tryGetInternetMessageId(item);
        return new Msg(entryId, messageId, from, subject, body, receivedAtIso);
    }

    private String tryGetInternetMessageId(Dispatch item) {
        try {
            Dispatch propertyAccessor = Dispatch.call(item, "PropertyAccessor").toDispatch();
            return Dispatch.call(propertyAccessor, "GetProperty", PR_INTERNET_MESSAGE_ID).getString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public void reply(Msg msg, String replyText) {
        try {
            Dispatch folder = resolveFolder();
            Dispatch items = Dispatch.get(folder, "Items").toDispatch();
            Dispatch unreadItems = Dispatch.call(items, "Restrict",
                    "[EntryID] = \"" + msg.getEntryId() + "\"").toDispatch();
            int count = Dispatch.get(unreadItems, "Count").getInt();
            if (count == 0) {
                log.warn("event=com_error operation=reply reason=original_message_not_found");
                return;
            }
            Dispatch original = Dispatch.call(unreadItems, "Item", new Variant(1)).toDispatch();
            Dispatch replyItem = Dispatch.call(original, "Reply").toDispatch();
            Dispatch.put(replyItem, "Body", replyText + "\n\n" + Dispatch.get(replyItem, "Body").getString());
            Dispatch.call(replyItem, "Send");
        } catch (RuntimeException e) {
            log.warn("event=com_error operation=reply reason={}", e.getMessage());
        }
    }

    public void shutdown() {
        try {
            ComThread.Release();
        } catch (RuntimeException e) {
            log.warn("event=com_error operation=shutdown reason={}", e.getMessage());
        }
    }
}
