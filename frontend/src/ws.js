import { useEffect, useRef } from 'react';
import { Client } from '@stomp/stompjs';

/**
 * One shared STOMP-over-WebSocket connection (Spring endpoint /ws).
 * subscribe(topic, handler) -> unsubscribe fn. Subscriptions are re-attached after a reconnect.
 */
const topics = new Map(); // topic -> { handlers:Set, sub }
let client = null;
let connected = false;

function attach(topic, t) {
  t.sub = client.subscribe(topic, (m) => {
    let d = m.body;
    try { d = JSON.parse(m.body); } catch { /* keep raw */ }
    t.handlers.forEach((h) => h(d));
  });
}

function connect() {
  if (client) return;
  const proto = window.location.protocol === 'https:' ? 'wss' : 'ws';
  client = new Client({ brokerURL: `${proto}://${window.location.host}/ws`, reconnectDelay: 3000 });
  client.onConnect = () => {
    connected = true;
    topics.forEach((t, topic) => attach(topic, t));
  };
  client.onWebSocketClose = () => {
    connected = false;
    topics.forEach((t) => { t.sub = null; });
  };
  client.activate();
}

export function subscribe(topic, handler) {
  connect();
  let t = topics.get(topic);
  if (!t) {
    t = { handlers: new Set(), sub: null };
    topics.set(topic, t);
    if (connected) attach(topic, t);
  }
  t.handlers.add(handler);
  return () => {
    t.handlers.delete(handler);
    if (t.handlers.size === 0) {
      try { t.sub?.unsubscribe(); } catch { /* ignore */ }
      topics.delete(topic);
    }
  };
}

/** Run handler for every message on a topic. */
export function useTopic(topic, handler) {
  const ref = useRef(handler);
  ref.current = handler;
  useEffect(() => {
    if (!topic) return undefined;
    return subscribe(topic, (d) => ref.current(d));
  }, [topic]);
}

/**
 * Call load() now and again (debounced) whenever any of the topics fires - this is what makes every
 * screen "live" without reloading the page.
 */
export function useLive(topicList, load, deps = []) {
  const loadRef = useRef(load);
  loadRef.current = load;
  const key = topicList.join('|');
  useEffect(() => {
    let timer = null;
    const fire = () => {
      clearTimeout(timer);
      timer = setTimeout(() => loadRef.current(), 250);
    };
    loadRef.current();
    const offs = topicList.map((t) => subscribe(t, fire));
    // safety net: even if the WebSocket is blocked (proxy, firewall) every screen still refreshes every 4 s
    const poll = setInterval(() => loadRef.current(), 4000);
    return () => { clearTimeout(timer); clearInterval(poll); offs.forEach((o) => o()); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, ...deps]);
}
