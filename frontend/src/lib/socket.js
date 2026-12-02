import { Client } from "@stomp/stompjs";
import { getToken } from "./api";

let stompClient = null;
const subscriptions = new Set();

const register = (client, entry) => {
  entry.subscription = client.subscribe(`/topic/boards/${entry.boardId}`, (message) => {
    try {
      entry.onEvent(JSON.parse(message.body));
    } catch (error) {
      console.error("Failed to handle board event", error);
    }
  });
  if (entry.connectedOnce) entry.onReconnect?.();
  entry.connectedOnce = true;
};

const getStompClient = () => {
  if (!stompClient) {
    const wsProtocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    const defaultWsUrl = window.location.port === "5173"
      ? "ws://localhost:8080/ws"
      : `${wsProtocol}//${window.location.host}/ws`;
    const client = new Client({
      brokerURL: import.meta.env.VITE_WS_URL || defaultWsUrl,
      reconnectDelay: 5000,
      heartbeatIncoming: 4000,
      heartbeatOutgoing: 4000,
    });
    client.beforeConnect = () => {
      const token = getToken();
      client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {};
    };
    client.onConnect = () => subscriptions.forEach((entry) => register(client, entry));
    client.onWebSocketClose = () => subscriptions.forEach((entry) => { entry.subscription = null; });
    stompClient = client;
  }
  return stompClient;
};

export const connectSocket = () => {
  const client = getStompClient();
  if (!client.active && getToken()) client.activate();
  return client;
};

export const disconnectSocket = () => {
  subscriptions.clear();
  if (stompClient?.active) {
    void stompClient.deactivate().catch((error) => console.error("Could not disconnect board updates", error));
  }
};

export const subscribeBoard = (boardId, onEvent, onReconnect) => {
  const entry = { boardId, onEvent, onReconnect, subscription: null, connectedOnce: false };
  subscriptions.add(entry);
  const client = connectSocket();
  if (client.connected) register(client, entry);
  return {
    unsubscribe: () => {
      subscriptions.delete(entry);
      if (client.connected) entry.subscription?.unsubscribe();
    },
  };
};
