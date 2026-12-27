package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Resolves an ordered set of platform recipes into a deterministic build sequence.
 * The sequence is descriptive only: no compiler, linker, or shell command is launched.
 */
public final class ArduinoBuildPlanSequence {
    public final boolean valid;
    public final List<ArduinoBuildPlan.Plan> steps;
    public final int failedStepIndex;
    public final String message;

    private ArduinoBuildPlanSequence(boolean valid, List<ArduinoBuildPlan.Plan> steps,
            int failedStepIndex, String message) {
        this.valid = valid;
        this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
        this.failedStepIndex = failedStepIndex;
        this.message = message;
    }

    private ArduinoBuildPlanSequence(boolean valid, List<ArduinoBuildPlan.Plan> steps,
            String message) {
        this(valid, steps, -1, message);
    }

    private ArduinoBuildPlanSequence(boolean valid, List<ArduinoBuildPlan.Plan> steps,
            int failedStepIndex, String message, boolean unused) {
        this(valid, steps, failedStepIndex, message);
    }

    /**
     * Resolve recipes in caller-provided order. Stops at the first invalid recipe so
     * downstream steps cannot be mistaken for a complete plan after an earlier failure.
     */
    public static ArduinoBuildPlanSequence create(ArduinoPlatformRecipe.Result platform,
            Map<String, String> boardProperties, List<String> recipeKeys) {
        List<ArduinoBuildPlan.Plan> plans = new ArrayList<>();
        if (recipeKeys == null || recipeKeys.isEmpty()) {
            return new ArduinoBuildPlanSequence(false, plans, 0,
                    "At least one ordered recipe key is required.");
        }
        for (int i = 0; i < recipeKeys.size(); i++) {
            String key = recipeKeys.get(i);
            ArduinoBuildPlan.Plan plan = ArduinoBuildPlan.create(platform, boardProperties, key);
            plans.add(plan);
            if (!plan.valid) {
                return new ArduinoBuildPlanSequence(false, plans, i,
                        "Build-plan sequence stopped at step " + (i + 1) + " (" + key + "): "
                                + plan.message);
            }
        }
        return new ArduinoBuildPlanSequence(true, plans,
                "Resolved " + plans.size() + " ordered recipe steps; none were executed.");
    }
}
