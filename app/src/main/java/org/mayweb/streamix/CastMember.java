package org.mayweb.streamix;

public class CastMember {

    public int personId;
    public String name;
    public String character;
    public String profileUrl;

    public CastMember(String name, String character, String profileUrl) {
        this(0, name, character, profileUrl);
    }

    public CastMember(int personId, String name, String character, String profileUrl) {
        this.personId = personId;
        this.name = name;
        this.character = character;
        this.profileUrl = profileUrl;
    }
}
