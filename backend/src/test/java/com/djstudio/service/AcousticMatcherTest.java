package com.djstudio.service;

import static org.junit.jupiter.api.Assertions.*;
import com.djstudio.domain.Models.Track;
import java.util.List;
import org.junit.jupiter.api.Test;

class AcousticMatcherTest {
    private final DjServices.AcousticMatcher matcher=new DjServices.AcousticMatcher();
    private Track track(double bpm,String key){return new Track("id","title","artist","album","","",bpm,key,.7,.7,List.of(),java.util.Map.of());}
    @Test void acceptsSameAndAdjacentCamelotKeysWithinEightPercent(){assertTrue(matcher.compatible(track(100,"8A"),track(107,"9A")));assertTrue(matcher.compatible(track(100,"8A"),track(93,"8B")));}
    @Test void acceptsHalfAndDoubleTimeWhenCompatible(){assertTrue(matcher.compatible(track(100,"8A"),track(49,"8A")));assertTrue(matcher.compatible(track(100,"8A"),track(202,"8A")));}
    @Test void rejectsTempoOrHarmonicClashes(){assertFalse(matcher.compatible(track(100,"8A"),track(110,"8A")));assertFalse(matcher.compatible(track(100,"8A"),track(100,"11A")));}
    @Test void acceptsCamelotWheelWrapAndRejectsMalformedKeys(){assertTrue(matcher.compatible(track(100,"1A"),track(100,"12A")));assertFalse(matcher.compatible(track(100,"8A"),track(100,"13A")));assertFalse(matcher.compatible(track(100,"8A"),track(100,"8C")));}
    @Test void selectedSegueAlwaysSatisfiesHardConstraintsAcrossCandidates(){
        Track source=track(100,"8A");
        List<Track> candidates=List.of(track(100,"11A"),track(109,"8A"),track(49,"8B"),track(107,"9A"),track(100,"8A"));
        var selection=matcher.bestSegue(source,candidates,.6);
        assertTrue(selection.isPresent());
        assertTrue(matcher.compatible(source,selection.get()));
    }
    @Test void twentySimulatedSegueSelectionsAllPassHardRules(){
        String[] compatibleKeys={"8A","7A","9A","8B"};
        Track source=track(100,"8A");
        for(int run=0;run<20;run++){
            List<Track> candidates=List.of(track(120,"8A"),track(92+run%17,compatibleKeys[run%compatibleKeys.length]),track(100,"11B"));
            var selection=matcher.bestSegue(source,candidates,run/20.0);
            assertTrue(selection.isPresent(),"Every simulated run has a compatible candidate");
            assertTrue(matcher.compatible(source,selection.get()),"Selected candidate must satisfy BPM and Camelot hard rules");
        }
    }
}
