package lv.towerdefense.api;

/** A Timefold Enterprise feature (score analysis) was requested but no valid license is loaded. */
public class LicenseRequiredException extends RuntimeException {

    public LicenseRequiredException() {
        super("Score analysis needs the Timefold Enterprise license, which was not supplied or is not valid. "
                + "Solving and the battle simulation work without it; see README.");
    }
}
