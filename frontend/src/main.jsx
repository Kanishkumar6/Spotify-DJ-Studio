import React, { useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  Activity, ArrowUpRight, AudioLines, ChevronDown, Disc3, Heart, Headphones,
  MessageCircle, MoreHorizontal, Music2, Pause, Play, Plus, Radio, Search,
  Send, SkipBack, SkipForward, Sparkles, ThumbsUp,
  Volume2, VolumeX, Users, Zap,
} from 'lucide-react';
import './style.css';

const API = import.meta.env.VITE_API_URL || 'http://localhost:8080/api';
const art = 'https://images.unsplash.com/photo-1519608487953-e999c86e7455?w=500';
const demo = [
  { id: 'a', title: 'Endless Space', artist: 'SolusLunes', album: 'Independent single', bpm: 100, key: '8A', energy: .45, valence: .62, artwork: art, audioUrl: 'https://upload.wikimedia.org/wikipedia/commons/3/36/SolusLunes_-_Solus-_Endless_Space_%28cc-by-3.0%29.mp3' },
  { id: 'b', title: 'Neon Tide', artist: 'Nori Vale', album: 'DJ Studio Sessions', bpm: 100, key: '8A', energy: .62, valence: .66, artwork: art },
  { id: 'c', title: 'Glass Harbor', artist: 'Nori Vale', album: 'DJ Studio Sessions', bpm: 104, key: '9A', energy: .72, valence: .74, artwork: 'https://images.unsplash.com/photo-1470225620780-dba8ba36b745?w=500' },
  { id: 'd', title: 'Dawn Signal', artist: 'Luma Field', album: 'DJ Studio Sessions', bpm: 98, key: '8B', energy: .48, valence: .70, artwork: 'https://images.unsplash.com/photo-1500530855697-b586d89ba3ee?w=500' },
];

function App() {
  const [auth, setAuth] = useState(() => { try { return JSON.parse(localStorage.getItem('dj-studio-session') || 'null'); } catch { return null; } });
  const [tracks, setTracks] = useState(demo);
  const [catalogLoaded, setCatalogLoaded] = useState(false);
  const [current, setCurrent] = useState(demo[0]);
  const [queue, setQueue] = useState(demo.slice(1));
  const [messages, setMessages] = useState([]);
  const [typingUsers, setTypingUsers] = useState([]);
  const [text, setText] = useState('');
  const [playing, setPlaying] = useState(false);
  const [sentiment, setSentiment] = useState(.5);
  const [hostConnected, setHostConnected] = useState(false);
  const [room, setRoom] = useState(null);
  const [code, setCode] = useState('');
  const [segue, setSegue] = useState(null);
  const [question, setQuestion] = useState('');
  const [answer, setAnswer] = useState(null);
  const [tab, setTab] = useState('For you');
  const [search, setSearch] = useState('');
  const [volume, setVolume] = useState(72);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [battle, setBattle] = useState(null);
  const [battleChoice, setBattleChoice] = useState('');
  const [analytics, setAnalytics] = useState(null);
  const [dashboard, setDashboard] = useState(null);
  const [recommendations, setRecommendations] = useState([]);
  const [joinCode, setJoinCode] = useState('');
  const [page, setPage] = useState(() => { const slug = window.location.hash.replace(/^#\/?/, '').replaceAll('-', ' '); return slug ? slug.replace(/\b\w/g, c => c.toUpperCase()) : 'Overview'; });
  const [liked, setLiked] = useState([]);
  const [notice, setNotice] = useState('');
  const audio = useRef(null);
  const socketRef = useRef(null);
  const typingTimer = useRef(null);
  const lastTypingAt = useRef(0);

  const request = async (path, options) => {
    const merged = { ...options, headers: { ...(options?.headers || {}) } };
    if (auth?.accessToken) merged.headers.Authorization = `Bearer ${auth.accessToken}`;
    let response = await fetch(`${API}${path}`, merged);
    if(response.status===401&&auth?.refreshToken&&!path.startsWith('/auth/')){
      try{
        const renewed=await fetch(`${API}/auth/refresh`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({refreshToken:auth.refreshToken})});
        if(!renewed.ok)throw new Error('Session expired. Please sign in again.');
        const next=await renewed.json();localStorage.setItem('dj-studio-session',JSON.stringify(next));setAuth(next);merged.headers.Authorization=`Bearer ${next.accessToken}`;response=await fetch(`${API}${path}`,merged);
      }catch(error){localStorage.removeItem('dj-studio-session');setAuth(null);throw error;}
    }
    if (!response.ok) throw new Error((await response.text()) || `Request failed (${response.status})`);
    return response.status === 204 ? null : response.json();
  };
  const headers = { 'Content-Type': 'application/json' };
  const flash = (message) => { setNotice(message); window.setTimeout(() => setNotice(''), 3500); };

  useEffect(() => {
    let cancelled = false;
    request('/tracks').then(async (items) => {
      if (cancelled) return;
      if (items?.length) setTracks(items.map(t => ({ ...t, artwork: t.artwork || art })));
      setCatalogLoaded(true);
    }).catch(error => { setCatalogLoaded(true); flash(`Could not load the track catalog: ${error.message}`); });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    if (!auth || room || !catalogLoaded || !tracks.length) return;
    let cancelled = false;
    const openLounge = async () => {
      const previousCode = localStorage.getItem('dj-studio-lounge');
      if (previousCode) {
        try { return await request(`/lounge/${previousCode}/join`, { method: 'POST', headers, body: JSON.stringify({}) }); }
        catch { localStorage.removeItem('dj-studio-lounge'); }
      }
      return request('/lounges', { method: 'POST', headers, body: JSON.stringify({ name: 'Friday Night Sessions', vibe: 'Feel good', maxParticipants: 50 }) });
    };
    openLounge()
      .then(async lounge => {
        if (cancelled) return;
        localStorage.setItem('dj-studio-lounge', lounge.inviteCode);
        setRoom(lounge); setCode(lounge.inviteCode); setSentiment(.5 + (lounge.sentiment || 0) / 2);
        const now = tracks.find(t => t.id === lounge.nowPlayingId) || tracks[0];
        setCurrent({ ...now, artwork: now.artwork || art });
        setQueue((lounge.queue || []).map(item => ({ ...item.track, artwork: item.track?.artwork || art, _id: item.id, votes: item.votes || 0 })));
        const history = await request(`/lounge/${lounge.inviteCode}/chat`);
        if (!cancelled) {
          setMessages(history.map(m => ({ id: m.id, name: m.username || 'guest', text: m.message, mood: m.mood })));
          request(`/lounge/${lounge.inviteCode}/battle`).then(setBattle).catch(() => setBattle(null));
        }
      }).catch(error => flash(`Backend connection issue: ${error.message}`));
    return () => { cancelled = true; };
  }, [auth, tracks, room, catalogLoaded]);

  useEffect(() => {
    if (!room || !auth?.accessToken) return;
    const scheme = API.startsWith('https') ? 'wss' : 'ws';
    let socket = null;
    let retryTimer = null;
    let retries = 0;
    let stopped = false;
    const connect = () => {
      socket = new WebSocket(`${scheme}://${new URL(API).host}/ws/lounge/${room.inviteCode}?token=${encodeURIComponent(auth.accessToken)}`);
      socketRef.current = socket;
      socket.onopen = () => { retries = 0; };
      socket.onclose = () => {
        if (socketRef.current === socket) socketRef.current = null;
        if (!stopped) { const delay = Math.min(10000, 750 * (2 ** retries++)); retryTimer = window.setTimeout(connect, delay); }
      };
      socket.onerror = () => socket.close();
      socket.onmessage = ({ data }) => {
      try {
        const event = JSON.parse(data);
        if (event.type === 'sentiment.updated') setSentiment(Math.max(0, Math.min(1, .5 + Number(event.data) / 2)));
        if (event.type === 'queue.updated') setQueue((event.data || []).map(i => ({ ...i.track, artwork: i.track?.artwork || art, _id: i.id, votes: i.votes || 0 })));
        if (event.type === 'chat.message') setMessages(m => m.some(x=>x.id===event.data.id)?m:[...m,{id:event.data.id,name:event.data.username||'guest',text:event.data.message,mood:event.data.mood}]);
        if (event.type === 'battle.opened' || event.type === 'battle.updated') setBattle(event.data);
        if (event.type === 'battle.resolved') setBattle(event.data);
        if (event.type === 'presence.snapshot') setHostConnected((event.data.users||[]).includes(room.hostId));
        if (event.type === 'presence.joined' && event.data.username === room.hostId) setHostConnected(true);
        if (event.type === 'presence.left' && event.data.username === room.hostId) setHostConnected(Boolean(event.data.online));
        if (event.type === 'chat.typing') setTypingUsers(users => event.data.typing ? [...new Set([...users, event.data.username])] : users.filter(name => name !== event.data.username));
        if (event.type === 'chat.reaction') flash(`${event.data.username} reacted ${event.data.emoji}`);
        if (event.type === 'participant.removed' && event.data.username === auth.username) { localStorage.removeItem('dj-studio-lounge'); setRoom(null); setCode(''); flash('You were removed from that lounge.'); }
        if (event.type === 'track.changed') {
          const next = tracks.find(track => track.id === event.data);
          if (next) { setCurrent(next); setTime(0); setPlaying(false); window.setTimeout(() => audio.current?.play().then(() => setPlaying(true)).catch(() => {}), 120); }
        }
        if (event.type === 'lounge.snapshot') { const snapshot=event.data; setRoom(snapshot); setQueue((snapshot.queue||[]).map(i=>({...i.track,_id:i.id,votes:i.votes||0,artwork:i.track?.artwork||art}))); const playingTrack=tracks.find(t=>t.id===snapshot.nowPlayingId); if(playingTrack)setCurrent(playingTrack); }
      } catch { /* Ignore malformed or older event formats. */ }
      };
    };
    connect();
    return () => { stopped = true; window.clearTimeout(retryTimer); socket?.close(); if (socketRef.current === socket) socketRef.current = null; };
  }, [room?.inviteCode, tracks, auth?.accessToken]);

  useEffect(() => {
    if (!auth) return;
    request('/recommendations').then(setRecommendations).catch(() => setRecommendations([]));
    request(`/dashboard/${encodeURIComponent(auth.username)}`).then(setDashboard).catch(() => setDashboard(null));
  }, [auth]);
  useEffect(() => {
    if (!auth || !tracks.length) return;
    request('/interactions/mine').then(history => {
      const likedIds = new Set(history.filter(item => item.liked).map(item => item.trackId));
      setLiked(tracks.filter(track => likedIds.has(track.id)));
    }).catch(() => {});
  }, [auth, tracks]);
  useEffect(() => {
    if (page === 'Analytics' && code) request(`/lounge/${code}/analytics`).then(setAnalytics).catch(error => flash(`Analytics unavailable: ${error.message}`));
  }, [page, code]);

  const filtered = useMemo(() => tracks.filter(t => `${t.title} ${t.artist}`.toLowerCase().includes(search.toLowerCase())), [tracks, search]);
  const play = async () => {
    if (!current?.audioUrl) { flash(`${current?.title || 'This track'} has no audio file. Add an audio URL to its track profile.`); return; }
    try { if (audio.current.paused) { await audio.current.play(); setPlaying(true); } else { audio.current.pause(); setPlaying(false); } }
    catch { setPlaying(false); flash('The audio file could not be loaded. Check your internet connection or the track URL.'); }
  };
  const playNext = async () => {
    try {
      const lounge = await request(`/lounge/${code}/next`, { method: 'POST' });
      const next = tracks.find(t => t.id === lounge.nowPlayingId);
      if (!next) { setQueue([]); flash('The queue is empty. Add a track to continue.'); return; }
      setCurrent(next); setQueue((lounge.queue || []).map(i => ({ ...i.track, _id: i.id, votes: i.votes || 0, artwork: i.track?.artwork || art })));
      setTime(0); setPlaying(false);
      if (next.audioUrl) setTimeout(() => audio.current?.play().then(() => setPlaying(true)).catch(() => {}), 100);
    } catch (error) { flash(`Could not advance the queue: ${error.message}`); }
  };
  const playPrevious = () => { if (audio.current) audio.current.currentTime = 0; setTime(0); };
  const addTrack = async (track) => {
    if (!code) { flash('The lounge is still starting. Try again in a moment.'); return; }
    try {
      const lounge = await request(`/lounge/${code}/queue`, { method: 'POST', headers, body: JSON.stringify({ trackId: track.id, username: 'you' }) });
      setQueue(lounge.queue.map(i => ({ ...i.track, _id: i.id, votes: i.votes || 0, artwork: i.track?.artwork || art })));
      flash(`${track.title} added to the queue.`);
    } catch (error) { flash(`Could not add track: ${error.message}`); }
  };
  const sendChat = async (event) => {
    event.preventDefault(); const message = text.trim();
    if (!message || !code) return;
    try {
      const saved = await request(`/lounge/${code}/chat`, { method: 'POST', headers, body: JSON.stringify({ username: 'you', message }) });
      setMessages(m => [...m, { id: saved.id, name: saved.username || 'you', text: saved.message, mood: saved.mood }]); setText('');
    } catch (error) { flash(`Message wasn’t sent: ${error.message}`); }
  };
  const announceTyping = () => {
    const socket = socketRef.current;
    const now = Date.now();
    if (socket?.readyState === WebSocket.OPEN && now - lastTypingAt.current > 900) {
      socket.send(JSON.stringify({ type: 'chat.typing', data: { typing: true } }));
      lastTypingAt.current = now;
    }
    window.clearTimeout(typingTimer.current);
    typingTimer.current = window.setTimeout(() => {
      if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ type: 'chat.typing', data: { typing: false } }));
    }, 1100);
  };
  const sendReaction = emoji => { const socket = socketRef.current; if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ type: 'chat.reaction', data: { emoji } })); };
  const vote = async (item) => {
    try {
      const lounge = await request(`/lounge/${code}/vote/${item._id || item.id}`, { method: 'POST', headers, body: JSON.stringify({ username: 'you' }) });
      setQueue(lounge.queue.map(i => ({ ...i.track, _id: i.id, votes: i.votes || 0, artwork: i.track?.artwork || art })));
    } catch (error) { flash(`Could not register vote: ${error.message}`); }
  };
  const makeSegue = async () => {
    try { const result = await request(`/lounge/${code}/segue`,{method:'POST'}); setSegue(result.available ? result : { banter: result.reason }); }
    catch (error) { flash(`AI DJ request failed: ${error.message}`); }
  };
  const askDj = async event => {
    event.preventDefault();
    if (!question.trim()) return;
    try { setAnswer(await request(`/lounge/${code}/ai/ask`, { method: 'POST', headers, body: JSON.stringify({ question: question.trim() }) })); setQuestion(''); }
    catch (error) { flash(`AI DJ could not answer: ${error.message}`); }
  };
  const createBattle = async (track) => {
    if (!track) { flash('Add a track to the queue before opening Soundclash.'); return; }
    try { const battleData = await request(`/lounge/${code}/battle`, { method: 'POST', headers, body: JSON.stringify({ trackId: track.id, username: 'you' }) }); setBattle(battleData); flash('Soundclash entry submitted.'); }
    catch (error) { flash(`Could not start Soundclash: ${error.message}`); }
  };
  const joinLounge = async () => {
    const target = joinCode.trim().toUpperCase();
    if (!target) { flash('Enter a lounge invite code.'); return; }
    try {
      const joined = await request(`/lounge/${encodeURIComponent(target)}/join`, { method: 'POST', headers, body: JSON.stringify({}) });
      localStorage.setItem('dj-studio-lounge', joined.inviteCode);
      setRoom(joined); setCode(joined.inviteCode); setSentiment(.5 + (joined.sentiment || 0) / 2);
      setCurrent(tracks.find(track => track.id === joined.nowPlayingId) || tracks[0]);
      setQueue((joined.queue || []).map(item => ({ ...item.track, artwork: item.track?.artwork || art, _id: item.id, votes: item.votes || 0 })));
      const history = await request(`/lounge/${joined.inviteCode}/chat`);
      setMessages(history.map(m => ({ id: m.id, name: m.username || 'guest', text: m.message, mood: m.mood })));
      request(`/lounge/${joined.inviteCode}/battle`).then(setBattle).catch(() => setBattle(null));
      setJoinCode(''); nav('Overview'); flash(`Joined ${joined.name}.`);
    } catch (error) { flash(`Could not join lounge: ${error.message}`); }
  };
  const setRoomRole = async (username, role) => {
    try { setRoom(await request(`/lounge/${code}/roles`, { method: 'POST', headers, body: JSON.stringify({ username, role }) })); flash(`${username} is now ${role.replace('_',' ').toLowerCase()}.`); }
    catch (error) { flash(`Could not change room role: ${error.message}`); }
  };
  const moderateParticipant = async (username, action, muted) => {
    try { setRoom(await request(`/lounge/${code}/${action}`, { method: 'POST', headers, body: JSON.stringify(action === 'mute' ? { username, muted } : { username }) })); flash(action === 'remove' ? `${username} removed from the lounge.` : `${username} ${muted ? 'muted' : 'unmuted'}.`); }
    catch (error) { flash(`Moderation failed: ${error.message}`); }
  };
  const castBattleVote = async (entryId = battleChoice) => {
    if (!battle?.id || !entryId) { flash('Choose a Soundclash candidate first.'); return; }
    try { setBattle(await request(`/battle/${battle.id}/vote`, { method: 'POST', headers, body: JSON.stringify({ entryId }) })); flash('Your Soundclash vote was counted.'); }
    catch (error) { flash(`Vote failed: ${error.message}`); }
  };
  const resolveBattle = async () => {
    if (!battle?.id) return;
    try { setBattle(await request(`/battle/${battle.id}/resolve`, { method: 'POST' })); flash('Soundclash resolved.'); }
    catch (error) { flash(`Could not resolve battle: ${error.message}`); }
  };
  const finishAuthentication = (session) => { localStorage.setItem('dj-studio-session',JSON.stringify(session));setRoom(null);setAuth(session);setPage('Overview');window.location.hash=''; };
  const signOut = async () => { try { await request('/auth/logout',{method:'POST',headers,body:JSON.stringify({refreshToken:auth?.refreshToken})}); } catch {} localStorage.removeItem('dj-studio-session');setRoom(null);setAuth(null);setCode(''); };
  useEffect(() => { const updateRoute = () => { const slug = window.location.hash.replace(/^#\/?/, '').replaceAll('-', ' '); setPage(slug ? slug.replace(/\b\w/g, c => c.toUpperCase()) : 'Overview'); }; window.addEventListener('hashchange', updateRoute); return () => window.removeEventListener('hashchange', updateRoute); }, []);
  const nav = (destination) => { setPage(destination); window.location.hash = `/${destination.toLowerCase().replaceAll(' ', '-')}`; window.scrollTo({ top: 0, behavior: 'smooth' }); };
  const goToPanel = (name) => { setTab(name); document.querySelector(name === 'Queue' ? '.queuePanel' : name === 'Discover' || name === 'For you' ? '.discoverPanel' : '.playerPanel')?.scrollIntoView({ behavior: 'smooth', block: 'center' }); };
  const toggleLike = async (track) => { if (!track?.id) return; const isLiked = liked.some(t => t.id === track.id); setLiked(list => isLiked ? list.filter(t => t.id !== track.id) : [...list, track]); try { await request('/interactions', { method: 'POST', headers, body: JSON.stringify({ trackId: track.id, playedSeconds: time, completed: false, liked: !isLiked }) }); refreshProfile(); } catch (error) { flash(`Could not save like: ${error.message}`); } };
  const invite = async () => { try { await navigator.clipboard.writeText(code); flash(`Invite code ${code} copied.`); } catch { flash(`Invite code: ${code}`); } };
  const formatTime = n => `${Math.floor((n || 0) / 60)}:${String(Math.floor((n || 0) % 60)).padStart(2, '0')}`;
  const refreshProfile = () => {
    request('/recommendations').then(setRecommendations).catch(() => {});
    if (auth?.username) request(`/dashboard/${encodeURIComponent(auth.username)}`).then(setDashboard).catch(() => {});
  };

  if (!auth) return <AuthScreen onAuthenticated={finishAuthentication}/>;
  return <div className="app">
    <audio ref={audio} src={current?.audioUrl || undefined} onTimeUpdate={() => setTime(audio.current?.currentTime || 0)} onLoadedMetadata={() => setDuration(audio.current?.duration || 0)} onEnded={async () => { try { await request('/interactions', { method: 'POST', headers, body: JSON.stringify({ trackId: current.id, playedSeconds: duration, completed: true, liked: liked.some(t => t.id === current.id) }) }); refreshProfile(); } catch {} playNext(); }} />
    <aside className="rail"><div className="brand"><AudioLines size={23}/></div>
      <button className={`railBtn ${page === 'Overview' ? 'active' : ''}`} title="Overview" onClick={() => nav('Overview')}><Radio/></button>
      <button className={`railBtn ${page === 'Discover' ? 'active' : ''}`} title="Discover tracks" onClick={() => nav('Discover')}><Search/></button>
      <button className={`railBtn ${page === 'Analytics' ? 'active' : ''}`} title="Room analytics" onClick={() => nav('Analytics')}><Activity/></button>
      <div className="railBottom"><div className="avatar">{(auth.username||'U')[0].toUpperCase()}</div></div>
    </aside>
    <aside className="sidebar"><div className="sideTop"><div><span className="eyebrow">YOUR WORKSPACE</span><h2>DJ Studio <ChevronDown size={14}/></h2></div><button className="icon" title="Create a lounge" onClick={() => nav('Your lounges')}><Plus size={17}/></button></div>
      <div className="sideNav"><button className={`sideItem ${page === 'Overview' ? 'selected' : ''}`} onClick={() => nav('Overview')}><Radio/> Overview</button><button className={`sideItem ${page === 'Your lounges' ? 'selected' : ''}`} onClick={() => nav('Your lounges')}><Headphones/> Your lounges</button><button className={`sideItem ${page === 'Liked tracks' ? 'selected' : ''}`} onClick={() => nav('Liked tracks')}><Heart/> Liked tracks</button></div>
      <div className="sideLabel">YOUR LOUNGES <button onClick={() => nav('Your lounges')}><Plus size={15}/></button></div><button className="lounge loungeOn" onClick={() => nav('Overview')}><span className="dot"/>{room?.name || 'Friday Night Sessions'}<span className="liveTiny">{room ? 'LIVE' : ''}</span></button>
      <div className="sideFoot"><div className="avatar">{(auth.username||'U')[0].toUpperCase()}</div><div><b>{auth.username}</b><small>{auth.role}</small></div><button title="Sign out" onClick={signOut}><MoreHorizontal size={18}/></button></div>
    </aside>
    <main className="main"><header className="topbar"><div className="crumb">Studio <span>/</span> <b>{page === 'Overview' ? room?.name || 'Friday Night Sessions' : page}</b></div><div className="topActions"><span className="liveBadge"><i/> {!room?'CONNECTING':hostConnected?'HOST ONLINE':'HOST DISCONNECTED · QUEUE PAUSED'}</span><div className="people"><div className="tinyAvatar">K</div><span>{room?.participants?.length || 1} participants</span></div><button className="share" onClick={invite}><Users size={15}/> Invite friends <ArrowUpRight size={13}/></button></div></header>
      {page === 'Overview' ? <div className="content">
        <div className="greeting"><div><span className="eyebrow">LIVE DJ LOUNGE</span><h1>Good evening, Kanish <span>✳</span></h1><p>Queue tracks, chat, and let the room shape the mix.</p></div><button className="primary" onClick={() => nav('Your lounges')}><Plus size={16}/> Manage lounges</button></div>
        <section className="hero"><div className="heroShade"/><div className="heroContent"><div className="liveBadge light"><i/> {room ? 'LIVE LOUNGE' : 'CONNECTING'}</div><h2>{room?.name || 'Friday Night Sessions'}</h2><p>{room?.vibe || 'Feel good'} · Collaborative listening</p><div className="heroMeta"><span><Users size={14}/> {room?.participants?.length || 1} listening</span><span className="metaSep"/><span><AudioLines size={14}/> {queue.length} in queue</span><button className="inviteCode" onClick={invite}>CODE &nbsp;{code || 'CONNECTING'} ↗</button></div></div><div className="heroArt"><div className="artStack"><img src={current?.artwork || art}/><img src={queue[0]?.artwork || art}/><img src={queue[1]?.artwork || art}/></div><span className="soundBars"><i/><i/><i/><i/><i/><i/><i/></span></div><div className="heroOrb"/></section>
        <div className="sectionHead"><div><h3>Your listening room</h3><p>Room energy updates as people chat.</p></div><button className="textButton" onClick={() => nav('Analytics')}>View analytics <ArrowUpRight size={14}/></button></div>
        <div className="stats"><div className="stat"><span className="statIcon purple"><Users/></span><div><small>IN THE ROOM</small><strong>{room?.participants?.length || 1} <em>listeners</em></strong><span className="statNote">Connected to the lounge</span></div></div><div className="stat"><span className="statIcon lime"><Activity/></span><div><small>ROOM ENERGY</small><strong>{Math.round(sentiment*100)}<em>%</em><div className="energyTrack"><i style={{width:`${sentiment*100}%`}}/></div></strong><span className="statNote">Based on recent chat</span></div></div><div className="stat"><span className="statIcon orange"><Music2/></span><div><small>UP NEXT</small><strong>{queue.length} <em>tracks</em></strong><span className="statNote">{queue[0]?.title || 'Queue is empty'}</span></div></div><div className="stat"><span className="statIcon blue"><Zap/></span><div><small>ROOM VIBE</small><strong>{room?.vibe || 'Feel good'}</strong><span className="statNote">Live lounge</span></div></div></div>
        <div className="sectionHead musicHead"><div><h3>The mix</h3><p>Playback and queue controls.</p></div><div className="tabs">{['For you','Queue','Discover'].map(x=><button className={tab===x?'tabOn':''} key={x} onClick={()=>goToPanel(x)}>{x}</button>)}</div></div>
        <div className="musicGrid"><section className="panel playerPanel"><div className="panelTitle"><span><Disc3 size={16}/> NOW PLAYING</span><button className="icon" title="Track details" onClick={() => flash(current?.audioUrl ? 'Demo music: SolusLunes — Endless Space (CC BY 3.0).' : 'This catalog entry has metadata only; add an audio URL to play it.')}><MoreHorizontal size={18}/></button></div>
          <div className="nowRow"><img className="cover" src={current?.artwork || art}/><div className="trackInfo"><h4>{current?.title || 'No track selected'}</h4><span>{current?.artist || 'Add a track to start'}</span><small>{current?.album} <i/> {current?.bpm} BPM · {current?.key}</small></div><button className="like" title="Like track" onClick={() => toggleLike(current)}><Heart size={17} fill={liked.some(t => t.id === current?.id) ? 'currentColor' : 'none'}/></button></div>
          <div className="progress"><div className="timeRow"><span>{formatTime(time)}</span><span>{formatTime(duration)}</span></div><input className="seek" aria-label="Seek track" type="range" min="0" max={duration || 1} value={Math.min(time,duration || 1)} onChange={e => { if(audio.current) audio.current.currentTime=Number(e.target.value); }}/></div>
          <div className="controls"><button title="Restart track" onClick={playPrevious}><SkipBack size={19}/></button><button className="play" onClick={play} title={playing ? 'Pause' : 'Play'}>{playing?<Pause size={19} fill="currentColor"/>:<Play size={19} fill="currentColor"/>}</button><button title="Play next" onClick={playNext}><SkipForward size={19}/></button><button title="Volume" onClick={() => document.querySelector('.volume input')?.focus()}><Volume2 size={16}/></button></div>
          <div className="volume"><VolumeX size={14}/><input aria-label="Volume" type="range" min="0" max="100" value={volume} onChange={e=>{setVolume(e.target.value);if(audio.current)audio.current.volume=Number(e.target.value)/100;}}/><span>{volume}%</span></div>
          <div className="aiCard"><div className="aiHead"><span><Sparkles size={15}/> AI DJ MOMENT</span><span className="aiPill">ACOUSTIC MATCH</span></div><p>Find the next track that fits this one.</p><button onClick={makeSegue}>Find the next segue <ArrowUpRight size={14}/></button>{segue&&<div className="segueResult">{segue.track?<><b>{segue.track.title} · {segue.track.key}</b><small>{segue.reason}</small><small>“{segue.banter}”</small></>:<small>{segue.banter}</small>}</div>}<form className="chatInput aiQuestion" onSubmit={askDj}><input value={question} onChange={event=>setQuestion(event.target.value)} placeholder="Ask about the current track…"/><button type="submit" title="Ask the AI DJ"><Send size={14}/></button></form>{answer&&<div className="segueResult"><b>{answer.answer}</b><small>{answer.grounded?'Grounded sources: ': 'No matching track facts found.'}{answer.sources?.map(source=>`${source.field}: ${source.value}`).join(' · ')}</small></div>}</div>
        </section>
        <section className="panel queuePanel"><div className="panelTitle"><span><Music2 size={16}/> UP NEXT <i className="count">{queue.length}</i></span><button className="textButton" onClick={()=>createBattle(queue[0])}><Zap size={14}/> Soundclash</button></div>{battle&&<div className="battle"><div><b>⚔ Soundclash {battle.status === 'RESOLVED' ? 'resolved' : 'is live'}</b><small>{battle.entries?.length || 0} candidates · {Object.keys(battle.votes || {}).length} votes</small></div>{battle.status !== 'RESOLVED' && <>{battle.entries?.map(entry=><button className={battleChoice===entry.id?'selected':''} key={entry.id} onClick={()=>setBattleChoice(entry.id)}>{entry.track.title} ({entry.votes||0})</button>)}<button onClick={()=>castBattleVote()}>Vote</button>{['HOST','CO_DJ','ADMIN'].includes(room?.participantRoles?.[auth.username]||auth.role)&&<button onClick={resolveBattle}>Resolve</button>}</>}</div>}
          <div className="queueRows">{queue.slice(0,5).map((t,i)=><div className="queueRow" key={t._id||t.id}><span className="queueNum">{String(i+1).padStart(2,'0')}</span><img src={t.artwork||art}/><div className="qInfo"><b>{t.title}</b><small>{t.artist} <i/> {t.bpm} BPM · {t.key}</small></div><button className="vote" onClick={()=>vote(t)} title="Vote for this track"><ThumbsUp size={14}/><span>{t.votes||0}</span></button><button className="icon" title="Submit to Soundclash" onClick={()=>createBattle(t)}><Zap size={15}/></button></div>)}</div><button className="addTracks" onClick={()=>goToPanel('Discover')}><Plus size={15}/> Add a track to the queue</button><div className="queueFooter"><span><i/> {room ? 'Queue saved to the lounge' : 'Connecting to lounge'}</span><button onClick={makeSegue}><Sparkles size={13}/> AI is listening</button></div>
        </section>
        <section className="panel chatPanel"><div className="panelTitle"><span><MessageCircle size={16}/> ROOM CHAT <i className="onlineDot"/></span><button className="icon" title="Reload chat" onClick={()=>code&&request(`/lounge/${code}/chat`).then(h=>setMessages(h.map(m=>({id:m.id,name:m.username||'guest',text:m.message,mood:m.mood})))).catch(e=>flash(e.message))}><MoreHorizontal size={18}/></button></div><div className="sentiment"><span className="sentEmoji">☀</span><div><b>The room is feeling {sentiment>.62?'good':sentiment<.38?'low':'steady'}</b><small>Sentiment from recent chat messages</small></div><span className="sentVal">{Math.round(sentiment*100)}%</span></div><div className="chatMessages">{messages.slice(-6).map((m,i)=><div className="message" key={m.id||i}><div className={`chatAvatar ca${i%3}`}>{(m.name||'g')[0].toUpperCase()}</div><div><div className="msgName">{m.name}<span>{i===messages.length-1?'now':''}</span></div><p>{m.text}</p></div>{m.mood==='POSITIVE'&&<span className="moodDot" title="Positive mood"/>}</div>)}{typingUsers.filter(name=>name!==auth.username).map(name=><small className="typing" key={name}>{name} is typing…</small>)}</div><div className="chatReactions">{['🔥','👍','❤️','🎵'].map(emoji=><button key={emoji} type="button" onClick={()=>sendReaction(emoji)} title={`React ${emoji}`}>{emoji}</button>)}</div><form className="chatInput" onSubmit={sendChat}><input value={text} onChange={e=>{setText(e.target.value);announceTyping();}} placeholder="Say something to the room…"/><button type="submit" title="Send message"><Send size={15}/></button></form></section>
        <section className="panel discoverPanel"><div className="panelTitle"><span><Sparkles size={16}/> {tab==='For you'?'RECOMMENDED FOR YOU':'TRACK CATALOG'}</span><button className="textButton" onClick={()=>nav('Discover')}>Open catalog <ArrowUpRight size={13}/></button></div>{tab==='For you'&&<p>Personalized from your listening activity and acoustic profile.</p>}<div className="discoverSearch"><Search size={14}/><input id="trackSearch" placeholder="Find your next track…" value={search} onChange={e=>setSearch(e.target.value)}/></div><div className="pickList">{tab==='For you'?recommendations.slice(0,5).map(item=><div className="pick" key={item.track.id}><img src={item.track.artwork||art}/><div><b>{item.track.title}</b><small>{item.reason}</small></div><span className="match">{Math.round(item.score*100)}%</span><button className="addBtn" title="Add to queue" onClick={()=>addTrack(item.track)}><Plus size={16}/></button></div>):filtered.slice(0,5).map(t=><div className="pick" key={t.id}><img src={t.artwork||art}/><div><b>{t.title}</b><small>{t.artist}</small></div><span className="match">{t.audioUrl?'AUDIO':'PROFILE'}</span><button className="addBtn" title="Add to queue" onClick={()=>addTrack(t)}><Plus size={16}/></button></div>)}</div></section></div>
      </div> : <PageView page={page} tracks={page === 'Liked tracks' ? liked : tracks} queue={queue} room={room} search={search} setSearch={setSearch} addTrack={addTrack} createRoom={() => nav('Overview')} volume={volume} setVolume={setVolume} analytics={analytics} dashboard={dashboard} recommendations={recommendations} joinCode={joinCode} setJoinCode={setJoinCode} joinLounge={joinLounge} canModerate={['HOST','CO_DJ','ADMIN'].includes(room?.participantRoles?.[auth.username]||auth.role)} canManageRoles={room?.hostId===auth.username||auth.role==='ADMIN'} setRoomRole={setRoomRole} moderateParticipant={moderateParticipant} />}
      <footer><span>Made for the moments in between.</span><span>DJ Studio <i/> {room ? 'Connected to lounge' : 'Connecting'} <i className="greenDot"/></span></footer>
    </main>{notice&&<div className="toast">{notice}</div>}</div>;
}

function PageView({ page, tracks, queue, room, search, setSearch, addTrack, createRoom, volume, setVolume, analytics, dashboard, recommendations, joinCode, setJoinCode, joinLounge, canModerate, canManageRoles, setRoomRole, moderateParticipant }) {
  const rows = tracks.filter(t => `${t.title} ${t.artist}`.toLowerCase().includes(search.toLowerCase()));
  return <div className="content pageView"><div className="greeting"><div><span className="eyebrow">DJ STUDIO</span><h1>{page}</h1><p>{page === 'Discover' ? 'Search the catalog and add a track to your lounge.' : page === 'Your lounges' ? 'Manage your listening rooms.' : page === 'Liked tracks' ? 'Your saved tracks.' : page === 'Analytics' ? 'Live stats from this listening session.' : 'Player and application preferences.'}</p></div></div>
    {page === 'Discover' && <><div className="discoverSearch pageSearch"><Search size={15}/><input placeholder="Search tracks or artists" value={search} onChange={e=>setSearch(e.target.value)}/></div><div className="libraryGrid">{rows.map(t=><div className="libraryTrack" key={t.id}><img src={t.artwork||art}/><b>{t.title}</b><small>{t.artist} · {t.bpm} BPM · {t.key}</small><button className="primary" onClick={()=>addTrack(t)}><Plus size={15}/> Add to queue</button></div>)}</div></>}
    {page === 'Your lounges' && <><section className="panel pagePanel"><h3>{room?.name || 'Friday Night Sessions'}</h3><p>{room ? `Invite code: ${room.inviteCode} · ${room.participants?.length || 1} participant` : 'Connecting to the local lounge…'}</p><p>Queue: {queue.length} tracks</p><button className="primary" onClick={createRoom}>Return to lounge <ArrowUpRight size={14}/></button></section><section className="panel pagePanel"><h3>Join a shared lounge</h3><p>Ask the host for their eight-character invite code.</p><form className="chatInput" onSubmit={event => {event.preventDefault();joinLounge();}}><input maxLength={8} value={joinCode} onChange={event=>setJoinCode(event.target.value.toUpperCase())} placeholder="Enter invite code"/><button type="submit">Join</button></form></section>{canModerate&&<section className="panel pagePanel"><h3>Room participants</h3>{(room?.participants||[]).map(name=><div className="pick" key={name}><div><b>{name}</b><small>{room?.participantRoles?.[name]|| (name===room?.hostId?'HOST':'LISTENER')}</small></div>{name!==room?.hostId&&<><button className="textButton" onClick={()=>moderateParticipant(name,'mute',!(room?.mutedParticipants||[]).includes(name))}>{(room?.mutedParticipants||[]).includes(name)?'Unmute':'Mute'}</button>{canManageRoles&&<><button className="textButton" onClick={()=>setRoomRole(name,'CO_DJ')}>Make Co-DJ</button><button className="textButton" onClick={()=>setRoomRole(name,'HOST')}>Transfer Host</button></>}<button className="textButton" onClick={()=>moderateParticipant(name,'remove')}>Remove</button></>}</div>)}</section>}</>}
    {page === 'Liked tracks' && <div className="libraryGrid">{rows.length ? rows.map(t=><div className="libraryTrack" key={t.id}><img src={t.artwork||art}/><b>{t.title}</b><small>{t.artist}</small><button className="primary" onClick={()=>addTrack(t)}><Plus size={15}/> Add to queue</button></div>) : <section className="panel pagePanel"><h3>No liked tracks yet</h3><p>Use the heart button in the player to save a track here.</p></section>}</div>}
    {page === 'Analytics' && <><div className="stats"><div className="stat"><span className="statIcon purple"><Users/></span><div><small>PEAK LISTENERS</small><strong>{analytics?.peakConcurrentParticipants ?? analytics?.participantCount ?? room?.participants?.length ?? 0}</strong></div></div><div className="stat"><span className="statIcon lime"><Music2/></span><div><small>QUEUE</small><strong>{queue.length} <em>tracks</em></strong></div></div><div className="stat"><span className="statIcon orange"><Zap/></span><div><small>SOUNDCLASHES</small><strong>{analytics?.soundclashBattles ?? 0}</strong></div></div><div className="stat"><span className="statIcon blue"><Activity/></span><div><small>AI QUESTIONS</small><strong>{analytics?.aiQuestions ?? 0}</strong></div></div></div><section className="panel pagePanel"><h3>Room activity</h3><p>{analytics ? `${analytics.eventCount} recorded events · ${analytics.durationSeconds} seconds · ${Math.round((room?.sentiment || 0)*100)}% current room energy` : 'Loading live lounge analytics…'}</p><p>Sentiment updates: {analytics?.sentimentTimeline?.length ?? 0}</p><h3>Your taste profile</h3><p>{dashboard ? `${dashboard.interactionCount} listening interactions · ${dashboard.likedCount} likes` : 'Play tracks and save favorites to build your profile.'}</p>{dashboard?.tasteProfile&&<p>Tempo range {Math.round(dashboard.tasteProfile.minBpm)}–{Math.round(dashboard.tasteProfile.maxBpm)} BPM · favorite keys {dashboard.tasteProfile.preferredKeys.join(', ')||'not enough data'} · energy {dashboard.tasteProfile.averageEnergy.toFixed(2)} · valence {dashboard.tasteProfile.averageValence.toFixed(2)}</p>}</section></>}
    {page === 'Discover' && recommendations?.length>0 && <section className="panel pagePanel"><h3>Recommended for you</h3><p>Ranked from your listening history and acoustic profile.</p><div className="pickList">{recommendations.slice(0,5).map(item=><div className="pick" key={item.track.id}><img src={item.track.artwork||art}/><div><b>{item.track.title}</b><small>{item.reason}</small></div><span className="match">{Math.round(item.score*100)}%</span><button className="addBtn" onClick={()=>addTrack(item.track)}><Plus size={16}/></button></div>)}</div></section>}
  </div>;
}

function AuthScreen({ onAuthenticated }) {
  const [mode,setMode]=useState('login');
  const [username,setUsername]=useState('');
  const [password,setPassword]=useState('');
  const [error,setError]=useState('');
  const [busy,setBusy]=useState(false);
  const submit=async event=>{
    event.preventDefault();setError('');setBusy(true);
    try {
      if(mode==='register') await fetch(`${API}/auth/register`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({username,password})}).then(async r=>{if(!r.ok)throw new Error((await r.json()).message||'Registration failed.');});
      const response=await fetch(`${API}/auth/login`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({username,password})});
      const data=await response.json();if(!response.ok)throw new Error(data.message||'Sign in failed.');onAuthenticated(data);
    } catch(e) { setError(e.message||'Could not connect to the DJ Studio API.'); }
    finally { setBusy(false); }
  };
  return <div className="authScreen"><div className="authCard"><div className="brand"><AudioLines size={23}/></div><span className="eyebrow">COLLABORATIVE LISTENING</span><h1>{mode==='login'?'Welcome back':'Create your account'}</h1><p>Sign in to create a lounge and sync your queue.</p><form onSubmit={submit}><label>Username<input autoComplete="username" required minLength={3} value={username} onChange={e=>setUsername(e.target.value)} placeholder="Your username"/></label><label>Password<input autoComplete={mode==='login'?'current-password':'new-password'} required minLength={8} type="password" value={password} onChange={e=>setPassword(e.target.value)} placeholder="At least 8 characters"/></label>{error&&<div className="authError">{error}</div>}<button className="primary authSubmit" disabled={busy}>{busy?'Please wait…':mode==='login'?'Sign in':'Create account'}</button></form><button className="authSwitch" onClick={()=>{setMode(mode==='login'?'register':'login');setError('');}}>{mode==='login'?"New here? Create an account":"Already registered? Sign in"}</button><small>Local project account. This does not use Spotify login.</small></div></div>;
}

createRoot(document.getElementById('root')).render(<App/>);
