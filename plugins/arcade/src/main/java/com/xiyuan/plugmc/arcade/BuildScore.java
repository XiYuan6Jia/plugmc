package com.xiyuan.plugmc.arcade;

record BuildScore(int correct,int wrong,int missing,int extra,int ticks) implements Comparable<BuildScore> {
	int total() { return correct+wrong+missing+extra; }
	int basis() { return 10000*correct/total(); }
	int points() { return basis()*10000 + (correct==0 ? 0 : Math.max(0,9999-ticks)); }
	public int compareTo(BuildScore other) {
		int accuracy=Integer.compare(other.correct*total(),correct*other.total());
		return accuracy!=0 ? accuracy : Integer.compare(ticks,other.ticks);
	}
	static class Count {
		int correct,wrong,missing,extra;
		int mark(String goal,String actual) {
			if (goal==null && actual==null) return -1;
			if (goal==null) { extra++; return 3; }
			if (actual==null) { missing++; return 2; }
			if (!goal.equals(actual)) { wrong++; return 1; }
			correct++; return 0;
		}
		BuildScore score(int ticks) { return new BuildScore(correct,wrong,missing,extra,ticks); }
	}
}
