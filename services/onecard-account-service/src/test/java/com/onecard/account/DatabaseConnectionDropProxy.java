package com.onecard.account;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class DatabaseConnectionDropProxy implements AutoCloseable {
    private final ServerSocket listener;
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();

    DatabaseConnectionDropProxy(String host, int port) throws IOException {
        listener = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"));
        workers.submit(() -> {
            while (!listener.isClosed()) {
                try {
                    Socket client = listener.accept();
                    Socket database = new Socket(host, port);
                    sockets.add(client);
                    sockets.add(database);
                    workers.submit(() -> copy(client, database));
                    workers.submit(() -> copy(database, client));
                } catch (IOException exception) {
                    if (!listener.isClosed()) throw new IllegalStateException(exception);
                }
            }
        });
    }

    int port() {
        return listener.getLocalPort();
    }

    void dropConnections() {
        for (Socket socket : sockets) {
            try {
                socket.setSoLinger(true, 0);
                socket.close();
            } catch (IOException ignored) {
            }
        }
        sockets.clear();
    }

    private void copy(Socket source, Socket target) {
        try (source; target) {
            source.getInputStream().transferTo(target.getOutputStream());
        } catch (IOException ignored) {
        } finally {
            sockets.remove(source);
            sockets.remove(target);
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
        dropConnections();
        workers.shutdownNow();
    }
}
