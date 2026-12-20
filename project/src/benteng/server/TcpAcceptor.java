package benteng.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Modul 3 (Thread - extends Thread) & Modul 5 (ServerSocket.accept()):
 * Menerima koneksi TCP klien baru dan membuat satu ClientHandler per klien.
 */
public class TcpAcceptor extends Thread {
    private final ServerSocket serverSocket;
    private final GameServer server;
    private int clientCounter = 0;

    public TcpAcceptor(ServerSocket serverSocket, GameServer server) {
        super("TcpAcceptor");
        this.serverSocket = serverSocket;
        this.server = server;
    }

    // accept() menunggu klien baru pada thread ini, kemudian menyerahkan socket ke ClientHandler.
    @Override
    public void run() {
        while (server.isRunning() && !serverSocket.isClosed()) {
            try {
                Socket link = serverSocket.accept();
                link.setTcpNoDelay(true);
                ClientHandler handler = new ClientHandler(link, server, ++clientCounter);
                if (server.trackConnection(handler)) handler.start();
                else handler.closeConnection();
            } catch (IOException e) {
                if (server.isRunning()) {
                    server.logServer("TcpAcceptor berhenti: " + e.getMessage());
                }
                break;
            }
        }
    }
}
