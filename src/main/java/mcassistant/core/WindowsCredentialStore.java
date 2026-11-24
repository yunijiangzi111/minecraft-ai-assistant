package mcassistant.core;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Windows 凭据管理器（CredWriteW / CredReadW / CredDeleteW）。
 * 只使用内存中的 JNA 调用，不经过命令行，也不把密钥写进任何文件。
 */
public final class WindowsCredentialStore implements CredentialStore {
    private static final int CRED_TYPE_GENERIC = 1;
    private static final int CRED_PERSIST_LOCAL_MACHINE = 2;
    private static final String USER_NAME = "mcassistant";

    private final Advapi32 advapi32;

    private WindowsCredentialStore(Advapi32 advapi32) {
        this.advapi32 = advapi32;
    }

    /** 非 Windows 或 JNA 不可用时返回 {@code null}，由调用方回落到内存存储。 */
    public static WindowsCredentialStore tryCreate() {
        try {
            String os = System.getProperty("os.name", "");
            if (!os.toLowerCase().contains("windows")) {
                return null;
            }
            Advapi32 api = Native.load("Advapi32", Advapi32.class);
            return new WindowsCredentialStore(api);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public String read(String target) {
        PointerByReference reference = new PointerByReference();
        if (!advapi32.CredReadW(new WString(target), CRED_TYPE_GENERIC, 0, reference)) {
            return null;
        }
        Pointer pointer = reference.getValue();
        if (pointer == null) {
            return null;
        }
        try {
            CredentialNative credential = new CredentialNative(pointer);
            credential.read();
            if (credential.CredentialBlob == null || credential.CredentialBlobSize <= 0) {
                return null;
            }
            byte[] blob = credential.CredentialBlob.getByteArray(0, credential.CredentialBlobSize);
            String value = new String(blob, StandardCharsets.UTF_16LE);
            return value.isEmpty() ? null : value;
        } catch (RuntimeException e) {
            return null;
        } finally {
            advapi32.CredFree(pointer);
        }
    }

    @Override
    public boolean write(String target, String secret) {
        if (secret == null || secret.isEmpty()) {
            return delete(target);
        }
        byte[] blob = secret.getBytes(StandardCharsets.UTF_16LE);
        Memory memory = new Memory(Math.max(1, blob.length));
        memory.write(0, blob, 0, blob.length);
        CredentialNative credential = new CredentialNative();
        credential.Flags = 0;
        credential.Type = CRED_TYPE_GENERIC;
        credential.TargetName = new WString(target);
        credential.Comment = new WString("Minecraft AI Assistant");
        credential.LastWritten = 0L;
        credential.CredentialBlobSize = blob.length;
        credential.CredentialBlob = memory;
        credential.Persist = CRED_PERSIST_LOCAL_MACHINE;
        credential.AttributeCount = 0;
        credential.Attributes = null;
        credential.TargetAlias = null;
        credential.UserName = new WString(USER_NAME);
        return advapi32.CredWriteW(credential, 0);
    }

    @Override
    public boolean delete(String target) {
        if (advapi32.CredDeleteW(new WString(target), CRED_TYPE_GENERIC, 0)) {
            return true;
        }
        // 已经不存在也算删除成功：再读一次确认读不到。
        return read(target) == null;
    }

    interface Advapi32 extends Library {
        boolean CredWriteW(CredentialNative credential, int flags);

        boolean CredReadW(WString target, int type, int flags, PointerByReference credential);

        boolean CredDeleteW(WString target, int type, int flags);

        void CredFree(Pointer buffer);
    }

    /** CREDENTIAL 的字段顺序必须与 Windows 结构体一致。 */
    public static final class CredentialNative extends Structure {
        public int Flags;
        public int Type;
        public WString TargetName;
        public WString Comment;
        public long LastWritten;
        public int CredentialBlobSize;
        public Pointer CredentialBlob;
        public int Persist;
        public int AttributeCount;
        public Pointer Attributes;
        public WString TargetAlias;
        public WString UserName;

        public CredentialNative() {
        }

        public CredentialNative(Pointer pointer) {
            super(pointer);
        }

        @Override
        protected List<String> getFieldOrder() {
            return List.of("Flags", "Type", "TargetName", "Comment", "LastWritten",
                    "CredentialBlobSize", "CredentialBlob", "Persist", "AttributeCount",
                    "Attributes", "TargetAlias", "UserName");
        }
    }
}
