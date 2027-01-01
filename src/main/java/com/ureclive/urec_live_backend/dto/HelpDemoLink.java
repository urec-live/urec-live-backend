package com.ureclive.urec_live_backend.dto;

/**
 * "Watch how it's done" media for one exercise, shown to a member after they call staff. The GIF is
 * the one an admin set, else the exercise's 3D demo ({@code demo} has all its angles; the GIF is one
 * of them, for app versions from before the demos), else a placeholder. Videos are always
 * placeholders for now. The {@code *Placeholder} flags let the app say a real demo is coming soon. A
 * URL is null only when its placeholder has been switched off in the settings.
 */
public class HelpDemoLink {

    private final String exerciseName;
    private final String gifUrl;
    private final boolean gifPlaceholder;
    private final String videoUrl;
    private final boolean videoPlaceholder;
    private final ExerciseDemo demo;

    public HelpDemoLink(String exerciseName, String gifUrl, boolean gifPlaceholder,
                        String videoUrl, boolean videoPlaceholder, ExerciseDemo demo) {
        this.exerciseName = exerciseName;
        this.gifUrl = gifUrl;
        this.gifPlaceholder = gifPlaceholder;
        this.videoUrl = videoUrl;
        this.videoPlaceholder = videoPlaceholder;
        this.demo = demo;
    }

    public String getExerciseName() { return exerciseName; }
    public String getGifUrl() { return gifUrl; }
    public boolean isGifPlaceholder() { return gifPlaceholder; }
    public String getVideoUrl() { return videoUrl; }
    public boolean isVideoPlaceholder() { return videoPlaceholder; }
    public ExerciseDemo getDemo() { return demo; }
}
