package com.farmlink.perf;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DelayProxy {

  private static final long SPIN_NANOS = 200_000;
  private static final Pattern PORT = Pattern.compile("127\\.0\\.0\\.1:(\\d+)");

  private record Chunk(byte[] data, int length, long due) {}

  record Totals(long roundTrips, long databaseNanos, long lateNanos) {
    Totals minus(Totals before) {
      return new Totals(
          roundTrips - before.roundTrips,
          databaseNanos - before.databaseNanos,
          lateNanos - before.lateNanos);
    }
  }

  private static final class Link {
    volatile boolean answered = true;
    volatile long sentToDatabase = System.nanoTime();

    void arrived(boolean fromApp) {
      long now = System.nanoTime();
      if (fromApp && answered) {
        answered = false;
        ROUND_TRIPS.increment();
      } else if (!fromApp && !answered) {
        answered = true;
        DATABASE_NANOS.add(now - sentToDatabase);
      }
    }

    void sending(boolean fromApp, long due) {
      long now = System.nanoTime();
      LATE_NANOS.add(now - due);
      if (fromApp) {
        sentToDatabase = now;
      }
    }
  }

  private static final LongAdder ROUND_TRIPS = new LongAdder();
  private static final LongAdder DATABASE_NANOS = new LongAdder();
  private static final LongAdder LATE_NANOS = new LongAdder();

  private DelayProxy() {}

  static Totals totals() {
    return new Totals(ROUND_TRIPS.sum(), DATABASE_NANOS.sum(), LATE_NANOS.sum());
  }

  static String route(String jdbcUrl, long oneWayMicros) {
    Matcher port = PORT.matcher(jdbcUrl);
    if (oneWayMicros < 0 || !port.find()) {
      return jdbcUrl;
    }
    int listening = start(Integer.parseInt(port.group(1)), oneWayMicros * 1_000);
    return port.replaceFirst("127.0.0.1:" + listening);
  }

  private static int start(int target, long delayNanos) {
    try {
      ServerSocket server = new ServerSocket(0, 128, InetAddress.getLoopbackAddress());
      Thread.ofPlatform().daemon().start(() -> accept(server, target, delayNanos));
      return server.getLocalPort();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void accept(ServerSocket server, int target, long delayNanos) {
    try (server) {
      while (true) {
        Socket client = server.accept();
        Socket upstream = new Socket(InetAddress.getLoopbackAddress(), target);
        client.setTcpNoDelay(true);
        upstream.setTcpNoDelay(true);
        Link link = new Link();
        relay(client, upstream, delayNanos, link, true);
        relay(upstream, client, delayNanos, link, false);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void relay(Socket from, Socket to, long delayNanos, Link link, boolean fromApp) {
    BlockingQueue<Chunk> queue = new ArrayBlockingQueue<>(256);
    Thread.ofPlatform().daemon().start(() -> read(from, queue, delayNanos, link, fromApp));
    Thread.ofPlatform().daemon().start(() -> write(from, to, queue, link, fromApp));
  }

  private static void read(
      Socket from, BlockingQueue<Chunk> queue, long delayNanos, Link link, boolean fromApp) {
    try {
      int length;
      do {
        byte[] data = new byte[16_384];
        length = readOrEnd(from, data);
        if (length > 0) {
          link.arrived(fromApp);
        }
        queue.put(new Chunk(data, length, System.nanoTime() + delayNanos));
      } while (length > 0);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static int readOrEnd(Socket from, byte[] data) {
    try {
      InputStream in = from.getInputStream();
      return in.read(data);
    } catch (IOException e) {
      return -1;
    }
  }

  private static void write(
      Socket from, Socket to, BlockingQueue<Chunk> queue, Link link, boolean fromApp) {
    try (from;
        to) {
      OutputStream out = to.getOutputStream();
      Chunk chunk = queue.take();
      while (chunk.length() > 0) {
        waitUntil(chunk.due());
        link.sending(fromApp, chunk.due());
        out.write(chunk.data(), 0, chunk.length());
        chunk = queue.take();
      }
    } catch (IOException e) {
      return;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void waitUntil(long due) {
    long left = due - System.nanoTime();
    if (left > SPIN_NANOS) {
      LockSupport.parkNanos(left - SPIN_NANOS);
    }
    while (System.nanoTime() < due) {
      Thread.onSpinWait();
    }
  }
}
