package net.flectone.pulse;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.netty.NettyManager;
import com.github.retrooper.packetevents.netty.buffer.ByteBufAllocationOperator;
import com.github.retrooper.packetevents.netty.buffer.ByteBufOperator;
import com.github.retrooper.packetevents.netty.channel.ChannelOperator;
import com.github.retrooper.packetevents.protocol.chat.ChatTypes;
import com.github.retrooper.packetevents.settings.PacketEventsSettings;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.Charset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class PacketEventsTestFixture {

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final ReentrantLock INSTALL_LOCK = new ReentrantLock();

    private PacketEventsTestFixture() {
    }

    public static void ensureInstalled() {
        if (INSTALLED.get() && PacketEvents.getAPI() != null) {
            return;
        }

        INSTALL_LOCK.lock();
        try {
            if (INSTALLED.get() && PacketEvents.getAPI() != null) {
                return;
            }

            install();
        } finally {
            INSTALL_LOCK.unlock();
        }
    }

    private static void install() {

        ByteBufOperator operator = new ByteBufOperator() {
            @Override
            public int capacity(Object buffer) {
                return ((ByteBuf) buffer).capacity();
            }

            @Override
            public Object capacity(Object buffer, int capacity) {
                return ((ByteBuf) buffer).capacity(capacity);
            }

            @Override
            public int readerIndex(Object buffer) {
                return ((ByteBuf) buffer).readerIndex();
            }

            @Override
            public Object readerIndex(Object buffer, int readerIndex) {
                return ((ByteBuf) buffer).readerIndex(readerIndex);
            }

            @Override
            public int writerIndex(Object buffer) {
                return ((ByteBuf) buffer).writerIndex();
            }

            @Override
            public Object writerIndex(Object buffer, int writerIndex) {
                return ((ByteBuf) buffer).writerIndex(writerIndex);
            }

            @Override
            public int readableBytes(Object buffer) {
                return ((ByteBuf) buffer).readableBytes();
            }

            @Override
            public int writableBytes(Object buffer) {
                return ((ByteBuf) buffer).writableBytes();
            }

            @Override
            public Object clear(Object buffer) {
                return ((ByteBuf) buffer).clear();
            }

            @Override
            public byte readByte(Object buffer) {
                return ((ByteBuf) buffer).readByte();
            }

            @Override
            public short readShort(Object buffer) {
                return ((ByteBuf) buffer).readShort();
            }

            @Override
            public int readMedium(Object buffer) {
                return ((ByteBuf) buffer).readMedium();
            }

            @Override
            public int readInt(Object buffer) {
                return ((ByteBuf) buffer).readInt();
            }

            @Override
            public long readUnsignedInt(Object buffer) {
                return ((ByteBuf) buffer).readUnsignedInt();
            }

            @Override
            public long readLong(Object buffer) {
                return ((ByteBuf) buffer).readLong();
            }

            @Override
            public void writeByte(Object buffer, int value) {
                ((ByteBuf) buffer).writeByte(value);
            }

            @Override
            public void writeShort(Object buffer, int value) {
                ((ByteBuf) buffer).writeShort(value);
            }

            @Override
            public void writeShortLE(Object buffer, int value) {
                ((ByteBuf) buffer).writeShortLE(value);
            }

            @Override
            public void writeMedium(Object buffer, int value) {
                ((ByteBuf) buffer).writeMedium(value);
            }

            @Override
            public void writeInt(Object buffer, int value) {
                ((ByteBuf) buffer).writeInt(value);
            }

            @Override
            public void writeLong(Object buffer, long value) {
                ((ByteBuf) buffer).writeLong(value);
            }

            @Override
            public Object getBytes(Object buffer, int index, byte[] destination) {
                return ((ByteBuf) buffer).getBytes(index, destination);
            }

            @Override
            public short getUnsignedByte(Object buffer, int index) {
                return ((ByteBuf) buffer).getUnsignedByte(index);
            }

            @Override
            public boolean isReadable(Object buffer) {
                return ((ByteBuf) buffer).isReadable();
            }

            @Override
            public Object copy(Object buffer) {
                return ((ByteBuf) buffer).copy();
            }

            @Override
            public Object duplicate(Object buffer) {
                return ((ByteBuf) buffer).duplicate();
            }

            @Override
            public boolean hasArray(Object buffer) {
                return ((ByteBuf) buffer).hasArray();
            }

            @Override
            public byte[] array(Object buffer) {
                return ((ByteBuf) buffer).array();
            }

            @Override
            public Object retain(Object buffer) {
                return ((ByteBuf) buffer).retain();
            }

            @Override
            public Object retainedDuplicate(Object buffer) {
                return ((ByteBuf) buffer).retainedDuplicate();
            }

            @Override
            public Object readSlice(Object buffer, int length) {
                return ((ByteBuf) buffer).readSlice(length);
            }

            @Override
            public Object readBytes(Object buffer, byte[] destination, int destinationIndex, int length) {
                return ((ByteBuf) buffer).readBytes(destination, destinationIndex, length);
            }

            @Override
            public Object readBytes(Object buffer, int length) {
                return ((ByteBuf) buffer).readBytes(length);
            }

            @Override
            public void readBytes(Object buffer, byte[] bytes) {
                ((ByteBuf) buffer).readBytes(bytes);
            }

            @Override
            public Object writeBytes(Object buffer, Object src) {
                return ((ByteBuf) buffer).writeBytes((ByteBuf) src);
            }

            @Override
            public Object writeBytes(Object buffer, byte[] bytes) {
                return ((ByteBuf) buffer).writeBytes(bytes);
            }

            @Override
            public Object writeBytes(Object buffer, byte[] bytes, int offset, int length) {
                return ((ByteBuf) buffer).writeBytes(bytes, offset, length);
            }

            @Override
            public boolean release(Object buffer) {
                return ((ByteBuf) buffer).release();
            }

            @Override
            public int refCnt(Object buffer) {
                return ((ByteBuf) buffer).refCnt();
            }

            @Override
            public Object skipBytes(Object buffer, int length) {
                return ((ByteBuf) buffer).skipBytes(length);
            }

            @Override
            public String toString(Object buffer, int index, int length, Charset charset) {
                return ((ByteBuf) buffer).toString(index, length, charset);
            }

            @Override
            public Object markReaderIndex(Object buffer) {
                return ((ByteBuf) buffer).markReaderIndex();
            }

            @Override
            public Object resetReaderIndex(Object buffer) {
                return ((ByteBuf) buffer).resetReaderIndex();
            }

            @Override
            public Object markWriterIndex(Object buffer) {
                return ((ByteBuf) buffer).markWriterIndex();
            }

            @Override
            public Object resetWriterIndex(Object buffer) {
                return ((ByteBuf) buffer).resetWriterIndex();
            }

            @Override
            public Object allocateNewBuffer(Object buffer) {
                return Unpooled.buffer();
            }
        };

        ByteBufAllocationOperator allocationOperator = new ByteBufAllocationOperator() {
            @Override
            public Object wrappedBuffer(byte[] bytes) {
                return Unpooled.wrappedBuffer(bytes);
            }

            @Override
            public Object copiedBuffer(byte[] bytes) {
                return Unpooled.copiedBuffer(bytes);
            }

            @Override
            public Object buffer() {
                return Unpooled.buffer();
            }

            @Override
            public Object buffer(int initialCapacity) {
                return Unpooled.buffer(initialCapacity);
            }

            @Override
            public Object directBuffer() {
                return Unpooled.directBuffer();
            }

            @Override
            public Object directBuffer(int initialCapacity) {
                return Unpooled.directBuffer(initialCapacity);
            }

            @Override
            public Object compositeBuffer() {
                return Unpooled.compositeBuffer();
            }

            @Override
            public Object compositeBuffer(int maxNumComponents) {
                return Unpooled.compositeBuffer(maxNumComponents);
            }

            @Override
            public Object emptyBuffer() {
                return Unpooled.EMPTY_BUFFER;
            }
        };

        NettyManager nettyManager = new NettyManager() {
            @Override
            public ChannelOperator getChannelOperator() {
                return null;
            }

            @Override
            public ByteBufOperator getByteBufOperator() {
                return operator;
            }

            @Override
            public ByteBufAllocationOperator getByteBufAllocationOperator() {
                return allocationOperator;
            }
        };

        ServerManager serverManager = mock(ServerManager.class);
        when(serverManager.getVersion()).thenReturn(ServerVersion.V_1_21_4);

        PacketEventsAPI<?> api = mock(PacketEventsAPI.class);
        when(api.getNettyManager()).thenReturn(nettyManager);
        when(api.getServerManager()).thenReturn(serverManager);
        when(api.getSettings()).thenReturn(new PacketEventsSettings().reEncodeByDefault(false));
        when(api.getLogger()).thenReturn(Logger.getAnonymousLogger());

        PacketEvents.setAPI(api);
        // Pre-warm PacketEvents static registries outside Mockito when(...) calls
        ChatTypes.CHAT.getName();
        INSTALLED.set(true);
    }
}
