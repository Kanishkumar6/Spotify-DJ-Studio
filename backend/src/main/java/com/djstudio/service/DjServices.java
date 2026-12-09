package com.djstudio.service;

import com.djstudio.domain.Models.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.*;

public final class DjServices {
    private DjServices() {}
    @Service public static class AcousticMatcher {
        private static final Pattern KEY = Pattern.compile("^(?:[1-9]|1[0-2])[AB]$");
        public boolean compatible(Track from, Track to) {
            double bpm = to.bpm();
            boolean tempo = inRange(bpm, from.bpm()) || inRange(bpm * 2, from.bpm()) || inRange(bpm / 2, from.bpm());
            return tempo && validKey(from.key()) && validKey(to.key()) && (from.key().equals(to.key()) || adjacent(from.key(),to.key()) || relative(from.key(),to.key()));
        }
        private boolean inRange(double value,double base) { return value >= base*.92 && value <= base*1.08; }
        private boolean validKey(String key) { return key != null && KEY.matcher(key).matches(); }
        private boolean adjacent(String a,String b) { if(a.charAt(a.length()-1)!=b.charAt(b.length()-1)) return false; int x=Integer.parseInt(a.substring(0,a.length()-1)), y=Integer.parseInt(b.substring(0,b.length()-1)); return Math.abs(x-y)==1 || Math.abs(x-y)==11; }
        private boolean relative(String a,String b) { return a.substring(0,a.length()-1).equals(b.substring(0,b.length()-1)) && a.charAt(1)!=b.charAt(1); }
        public Optional<Track> bestSegue(Track current,List<Track> candidates,double sentiment) {return bestSegue(current,candidates,sentiment,Set.of());}
        public Optional<Track> bestSegue(Track current,List<Track> candidates,double sentiment,Set<String> recentlyPlayed) {
            double targetEnergy=Math.max(0,Math.min(1,.5+sentiment*.35));
            return candidates.stream().filter(t->compatible(current,t)).max(Comparator.comparingDouble(t->.5*harmonic(current,t)+.3*(1-Math.abs(t.energy()-targetEnergy))+.2*(recentlyPlayed.contains(t.id())?0:1)));
        }
        private double harmonic(Track a,Track b) { return a.key().equals(b.key())?1:(relative(a.key(),b.key())?.8:.6); }
    }
    @Service public static class SentimentEngine {
        private static final Set<String> POS=Set.of("love","great","amazing","🔥","yes","good","vibe","beautiful","awesome","happy");
        private static final Set<String> NEG=Set.of("bad","boring","hate","tired","slow","awful","sad","stop","nope","ugh");
        private final Map<String,Deque<Double>> windows=new ConcurrentHashMap<>();
        public Mood classify(String message) { String text=message.toLowerCase(Locale.ROOT); long p=POS.stream().filter(text::contains).count(), n=NEG.stream().filter(text::contains).count(); return p>n?Mood.POSITIVE:n>p?Mood.NEGATIVE:Mood.NEUTRAL; }
        public double add(String room,String message) { Mood mood=classify(message); double score=mood==Mood.POSITIVE?1:mood==Mood.NEGATIVE?-1:0; var q=windows.computeIfAbsent(room,k->new ArrayDeque<>()); synchronized(q){q.addLast(score);if(q.size()>30)q.removeFirst();return q.stream().mapToDouble(Double::doubleValue).average().orElse(0);} }
    }
    @Service public static class LiveRooms {
        private static final Logger log=LoggerFactory.getLogger(LiveRooms.class);
        private final Map<String, java.util.concurrent.CopyOnWriteArrayList<Sinks.Many<Event>>> sinks=new ConcurrentHashMap<>();
        private final Map<String, Map<String, Integer>> online=new ConcurrentHashMap<>();
        public Flux<Event> events(String room) {
            return Flux.defer(() -> {
                String roomKey=key(room);
                Sinks.Many<Event> client=Sinks.many().unicast().onBackpressureBuffer();
                var subscribers=sinks.computeIfAbsent(roomKey,ignored->new java.util.concurrent.CopyOnWriteArrayList<>());
                subscribers.add(client);
                return client.asFlux().doFinally(signal->{log.info("Room event subscriber ended for {}: {}",roomKey,signal);subscribers.remove(client);if(subscribers.isEmpty())sinks.remove(roomKey,subscribers);});
            });
        }
        public void publish(String room,String type,Object data) {
            var subscribers=sinks.get(key(room));
            if(subscribers==null)return;
            Event event=new Event(type,data,Instant.now());
            subscribers.forEach(client->{var result=client.tryEmitNext(event);if(result.isFailure())log.warn("Could not deliver room event {}: {}",type,result);});
        }
        public void connected(String room,String username) { online.computeIfAbsent(key(room),ignored->new ConcurrentHashMap<>()).merge(username,1,Integer::sum); }
        public void disconnected(String room,String username) {
            Map<String,Integer> members=online.get(key(room)); if(members==null)return;
            members.computeIfPresent(username,(name,count)->count<=1?null:count-1);
            if(members.isEmpty())online.remove(key(room),members);
        }
        public boolean isConnected(String room,String username) { return online.getOrDefault(key(room),Map.of()).getOrDefault(username,0)>0; }
        public Set<String> onlineUsers(String room) { return Set.copyOf(online.getOrDefault(key(room),Map.of()).keySet()); }
        private String key(String room) { return room.toUpperCase(Locale.ROOT); }
    }
}
