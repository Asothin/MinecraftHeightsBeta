#!/bin/bash
S=/home/claude/scripts/hbtest.sh
cd /home/claude/hb && bash build_test.sh > /dev/null 2>&1
{
MP=none $S n_van_full full n_van yes none
MP=none $S n_van_vanilla vanilla n_van no none
MP=none $S n_van_recheck recheck n_van yes none
$S m_van_full full m_van yes none
$S of_hdg_full full of_hdg yes none ../ext2/of_hdg
$S of_hdsg_full full of_hdsg yes none ../ext2/of_hdsg
$S dbr_van_full full dbr_van yes full ../ext2/dbr_van
$S dbr_hdg_full full dbr_hdg yes full ../ext2/dbr_hdg ../ext2/of_hdg
$S dbr_hdsg_full full dbr_hdsg yes full ../ext2/dbr_hdsg ../ext2/of_hdsg
$S dbr_hdsg_vanilla vanilla dbr_hdsg no none
$S dbr_hdsg_recheck recheck dbr_hdsg yes full ../ext2/dbr_hdsg ../ext2/of_hdsg
echo ALLDONE
} 2>&1 | grep -v Picked > /home/claude/probe/run_all12.txt
