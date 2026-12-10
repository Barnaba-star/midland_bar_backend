package com.midland.bar.Bar;

import com.midland.bar.Setting.Repository.BranchRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** One agent, one code across an owner's branches (owner, 2026-12-10): the query runs and keeps the branch itself. */
@SpringBootTest
class SameOwnerBranchesTest {

    @Autowired BranchRepository branchRepository;

    @Test
    void sameOwnerBranchesRunsAndIncludesItself() {
        var any = branchRepository.findAll().stream().findFirst();
        String uid = any.map(b -> b.getUid()).orElse("no-such-branch");
        var list = branchRepository.sameOwnerBranches(uid);
        System.out.println("sameOwnerBranches(" + uid + ") = " + list);
        assertTrue(list.contains(uid));
    }
}
