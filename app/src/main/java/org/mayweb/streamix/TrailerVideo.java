package org.mayweb.streamix;

public class TrailerVideo {
	public String name;
	public String type;
	public String site;
	public String key;
	public String thumbnailUrl;
	public String videoUrl;
	
	public TrailerVideo(String name, String type, String site, String key) {
		this.name = name;
		this.type = type;
		this.site = site;
		this.key = key;
		
		if (key != null) {
			key = key.trim();
		}
		
		if ("YouTube".equalsIgnoreCase(site) && key != null && !key.isEmpty()) {
			this.thumbnailUrl = "https://i.ytimg.com/vi/" + key + "/hqdefault.jpg";
			this.videoUrl = "https://www.youtube.com/watch?v=" + key;
		} else {
			this.thumbnailUrl = "";
			this.videoUrl = "";
		}
	}
}
