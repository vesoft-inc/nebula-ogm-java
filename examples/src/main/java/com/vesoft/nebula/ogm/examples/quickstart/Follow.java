package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;

@RelationshipEntity
public class Follow {
    @StartNode
    private Player follower;
    @EndNode
    private Player followed;

    public Follow() {
    }

    public Follow(Player follower, Player followed) {
        this.follower = follower;
        this.followed = followed;
    }

    public Player getFollower() {
        return follower;
    }

    public Player getFollowed() {
        return followed;
    }
}
