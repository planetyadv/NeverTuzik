package dev.bench.s2mem;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

public final class MemClient implements Closeable {

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    public MemClient(String host, int port) throws IOException {
        socket = new Socket(host, port);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    public int pid() throws IOException {
        out.writeByte(0x04);
        out.flush();
        int h = in.readUnsignedByte();
        if (h != 0x84) {
            throw new IOException("pid opcode " + h);
        }
        return in.readInt();
    }

    public byte[] read(long addr, int len) throws IOException {
        out.writeByte(0x01);
        out.writeLong(addr);
        out.writeInt(len);
        out.flush();
        int h = in.readUnsignedByte();
        if (h != 0x81) {
            throw new IOException("read opcode " + h);
        }
        int n = in.readInt();
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    public void write(long addr, byte[] data) throws IOException {
        out.writeByte(0x02);
        out.writeLong(addr);
        out.writeInt(data.length);
        out.write(data);
        out.flush();
        int h = in.readUnsignedByte();
        int ok = in.readUnsignedByte();
        if (h != 0x82 || ok != 1) {
            throw new IOException("write failed");
        }
    }

    public long[] scan(int type, long value) throws IOException {
        out.writeByte(0x10);
        out.writeByte(type);
        out.writeLong(value);
        out.flush();
        int h = in.readUnsignedByte();
        if (h != 0x90) {
            throw new IOException("scan opcode " + h);
        }
        int n = in.readInt();
        long[] a = new long[n];
        for (int i = 0; i < n; i++) {
            a[i] = in.readLong();
        }
        return a;
    }

    public long[] filter(int type, long value, long[] addrs) throws IOException {
        out.writeByte(0x11);
        out.writeByte(type);
        out.writeLong(value);
        out.writeInt(addrs.length);
        for (long a : addrs) {
            out.writeLong(a);
        }
        out.flush();
        int h = in.readUnsignedByte();
        if (h != 0x91) {
            throw new IOException("filter opcode " + h);
        }
        int n = in.readInt();
        long[] a = new long[n];
        for (int i = 0; i < n; i++) {
            a[i] = in.readLong();
        }
        return a;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
