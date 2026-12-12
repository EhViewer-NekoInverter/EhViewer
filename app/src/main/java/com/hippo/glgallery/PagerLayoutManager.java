/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.hippo.glgallery;

import android.content.Context;
import android.graphics.Rect;
import android.util.Log;
import android.view.animation.Interpolator;

import androidx.annotation.IntDef;
import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.BitSet;

import com.hippo.glview.anim.Animation;
import com.hippo.glview.view.GLView;
import com.hippo.glview.widget.GLProgressView;
import com.hippo.glview.widget.GLTextureView;
import com.hippo.yorozuya.AnimationUtils;
import com.hippo.yorozuya.AssertUtils;
import com.hippo.yorozuya.MathUtils;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

class PagerLayoutManager extends GalleryView.LayoutManager implements GalleryPageView.OnLoadedListener {
    public static final int MODE_LEFT_TO_RIGHT = 0;
    public static final int MODE_RIGHT_TO_LEFT = 1;
    private static final String TAG = PagerLayoutManager.class.getSimpleName();
    private static final float SCALE_MIN = 0.1f;
    private static final float SCALE_MAX = 10.0f;
    private static final Interpolator SMOOTH_SCROLLER_INTERPOLATOR = t -> {
        t -= 1.0f;
        return t * t * t * t * t + 1.0f;
    };
    private final SmoothScroller mSmoothScroller;
    private final PageFling mPageFling;
    private final SmoothScaler mSmoothScaler;
    private final BitSet mDetectedSpreads = new BitSet();
    private final Rect mTempRect = new Rect();
    private final android.graphics.Matrix mPairMatrix = new android.graphics.Matrix();
    private final android.graphics.RectF mBaseRectPrimary = new android.graphics.RectF();
    private final android.graphics.RectF mBaseRectSecondary = new android.graphics.RectF();
    private final android.graphics.RectF mDstRectPrimary = new android.graphics.RectF();
    private final android.graphics.RectF mDstRectSecondary = new android.graphics.RectF();
    private final android.graphics.RectF mTempRectF1 = new android.graphics.RectF();
    private final android.graphics.RectF mTempRectF2 = new android.graphics.RectF();
    private final android.graphics.RectF mTempRectF = new android.graphics.RectF();
    private final float[] mMatrixValues = new float[9];
    private final float[] mPairLayoutValues = new float[9];
    private GalleryView.Adapter mAdapter;
    private GLProgressView mProgress;
    private String mErrorStr;
    private GLTextureView mErrorView;
    private GalleryPageView mPrevious;
    private GalleryPageView mCurrent;
    private GalleryPageView mNext;
    private GalleryPageView mPreviousSecondary;
    private GalleryPageView mCurrentSecondary;
    private GalleryPageView mNextSecondary;
    private boolean mPendingPairRebind;
    private boolean mPendingCurrentPairReset;
    private boolean mPairUserScaled;
    private boolean mDoublePageMode = false;
    private boolean mDoublePageOffset = false;
    @Mode
    private int mMode = MODE_RIGHT_TO_LEFT;
    private int mScaleMode;
    private int mStartPosition;
    private final ScaleState mScaleState;
    private float mPairBaseScale = 1.0f;
    private int mOffset;
    private boolean mCanScrollBetweenPages = false;
    private boolean mStopAnimationFinger;
    private int mInterval;
    private int mIndex;
    private int mRequestedIndex = GalleryPageView.INVALID_INDEX;

    public PagerLayoutManager(Context context, @NonNull GalleryView galleryView,
            int scaleMode, int startPoint, float scaleValue, int interval) {
        super(galleryView);

        mScaleMode = scaleMode;
        mStartPosition = startPoint;
        mScaleState = new ScaleState(scaleValue);

        mInterval = interval;
        mSmoothScroller = new SmoothScroller();
        mPageFling = new PageFling(context);
        mSmoothScaler = new SmoothScaler();
    }

    public void setDoublePageMode(boolean enabled) {
        if (mDoublePageMode == enabled) {
            return;
        }
        if (mAdapter != null && mAdapter.size() > 0) {
            mIndex = getRequestedIndex(mAdapter.size());
        }
        mDoublePageMode = enabled;
        if (mAdapter != null) {
            cancelAllAnimations();
            removeProgress();
            removeErrorView();
            removeAllPages();
            resetParameters();
            mGalleryView.requestFill();
        }
    }

    public void setDoublePageOffset(boolean enabled) {
        if (mDoublePageOffset == enabled) {
            return;
        }
        if (mAdapter != null && mAdapter.size() > 0) {
            mIndex = getRequestedIndex(mAdapter.size());
        }
        mDoublePageOffset = enabled;
        if (mAdapter != null) {
            cancelAllAnimations();
            removeProgress();
            removeErrorView();
            removeAllPages();
            resetParameters();
            mGalleryView.requestFill();
        }
    }

    public void setInterval(int interval) {
        if (mInterval == interval) {
            return;
        }
        mInterval = interval;

        if (mAdapter != null) {
            int index = getInternalCurrentIndex();
            GalleryView.Adapter adapter = onDetach();
            onAttach(adapter);
            setCurrentIndex(index);
            mGalleryView.requestFill();
        }
    }

    private int getRequestedIndex(int size) {
        int index = mRequestedIndex;
        if (index == GalleryPageView.INVALID_INDEX) {
            index = getCurrentIndex();
            if (index == GalleryPageView.INVALID_INDEX) index = mIndex;
        }
        if (index < 0) {
            return 0;
        }
        if (index >= size) {
            return size - 1;
        }
        return index;
    }

    static int requestedIndexAfterTurn(int requestedIndex, int pairStart, boolean preserveRequestedIndex) {
        return preserveRequestedIndex ? requestedIndex : pairStart;
    }

    static boolean currentPairChanged(int oldStart, int oldSize, int newStart, int newSize) {
        return oldStart != newStart || oldSize != newSize;
    }

    static boolean canScaleLoadedPage(boolean doublePage, boolean primaryLoaded, boolean secondaryLoaded) {
        return primaryLoaded || (doublePage && secondaryLoaded);
    }

    static final class ScaleState {
        float value;
        float pairFixedScale;

        ScaleState(float value) {
            this.value = value;
            resetPair();
        }

        void resetPair() {
            pairFixedScale = value;
        }
    }

    private void resetParameters() {
        mOffset = 0;
        mCanScrollBetweenPages = false;
        mStopAnimationFinger = false;
        resetPairTransform();
    }

    private void resetPairTransform() {
        mBaseRectPrimary.setEmpty();
        mBaseRectSecondary.setEmpty();
        mDstRectPrimary.setEmpty();
        mDstRectSecondary.setEmpty();
        mPairMatrix.reset();
        mScaleState.resetPair();
        mPairBaseScale = 1.0f;
        mPairUserScaled = false;
    }

    // Helper: get the slot number for an index
    // With offset ON: slot 0 = index 0, slot 1 = indices 1-2, slot 2 = indices
    // 3-4...
    // With offset OFF: slot 0 = indices 0-1, slot 1 = indices 2-3...
    private static int getSlotForIndex(boolean doublePageOffset, int index) {
        if (doublePageOffset) {
            if (index == 0)
                return 0;
            return (index + 1) / 2;
        } else {
            return index / 2;
        }
    }

    private static int getSlotStart(boolean doublePageOffset, int slot) {
        if (doublePageOffset) {
            if (slot == 0)
                return 0;
            return slot * 2 - 1; // slot 1→1, slot 2→3, slot 3→5...
        } else {
            return slot * 2; // slot 0→0, slot 1→2, slot 2→4...
        }
    }

    static boolean isSpreadIndex(@NonNull BitSet detectedSpreads, int index) {
        return index >= 0 && detectedSpreads.get(index);
    }

    static boolean updateDetectedSpread(@NonNull BitSet detectedSpreads,
            int index, int width, int height) {
        boolean wasSpread = isSpreadIndex(detectedSpreads, index);
        detectedSpreads.set(index, width > height);
        return wasSpread != isSpreadIndex(detectedSpreads, index);
    }

    private boolean isSpread(int index) {
        return isSpreadIndex(mDetectedSpreads, index);
    }

    static int computePairStart(boolean doublePageMode, boolean doublePageOffset,
            @NonNull BitSet detectedSpreads, int index) {
        if (!doublePageMode || index < 0)
            return index;

        // If the index itself is a spread, it's always its own start
        if (isSpreadIndex(detectedSpreads, index))
            return index;

        int slot = getSlotForIndex(doublePageOffset, index);
        int slotStart = getSlotStart(doublePageOffset, slot);

        // If the slot-start is a spread, the second page of the slot becomes its own
        // solo start
        if (slotStart != index && isSpreadIndex(detectedSpreads, slotStart)) {
            return index;
        }
        return slotStart;
    }

    static int computePairSize(boolean doublePageMode, boolean doublePageOffset,
            @NonNull BitSet detectedSpreads, int size, int index) {
        if (!doublePageMode)
            return 1;
        if (isSpreadIndex(detectedSpreads, index))
            return 1;
        if (doublePageOffset && index == 0)
            return 1;
        if (index >= size - 1)
            return 1;
        if (isSpreadIndex(detectedSpreads, index + 1))
            return 1;

        // Check if this is a slot-start position
        int slot = getSlotForIndex(doublePageOffset, index);
        int slotStart = getSlotStart(doublePageOffset, slot);

        return index == slotStart ? 2 : 1;
    }

    public int getPairStart(int index) {
        return computePairStart(mDoublePageMode, mDoublePageOffset, mDetectedSpreads, index);
    }

    public int getPairSize(int index) {
        return computePairSize(mDoublePageMode, mDoublePageOffset, mDetectedSpreads, mAdapter.size(), index);
    }

    private boolean cancelAllAnimations() {
        boolean running = mSmoothScroller.isRunning() ||
                mPageFling.isRunning() ||
                mSmoothScaler.isRunning();
        mSmoothScroller.cancel();
        mPageFling.cancel();
        mSmoothScaler.cancel();
        return running;
    }

    public void setMode(@Mode int mode) {
        if (mMode == mode) {
            return;
        }

        mMode = mode;
        if (mAdapter != null) {
            // It is attached, refill
            // Cancel all animations
            cancelAllAnimations();
            // Remove all view
            removeProgress();
            removeErrorView();
            removeAllPages();
            // Reset parameters
            resetParameters();
            // Request fill
            mGalleryView.requestFill();
        }
    }

    private void updatePagesScaleOffset() {
        GalleryPageView[] pages = { mPrevious, mCurrent, mNext, mPreviousSecondary, mCurrentSecondary, mNextSecondary };
        for (GalleryPageView page : pages) {
            if (page != null) {
                page.getImageView().setScaleOffset(mScaleMode, mStartPosition, mScaleState.value);
            }
        }
    }

    public void setScaleMode(int scaleMode) {
        if (mScaleMode == scaleMode) {
            return;
        }
        mScaleMode = scaleMode;
        updatePagesScaleOffset();
        if (mDoublePageMode && mAdapter != null) {
            cancelAllAnimations();
            resetPairTransform();
            mGalleryView.requestFill();
        }
    }

    public void setStartPosition(int startPosition) {
        if (mStartPosition == startPosition) {
            return;
        }
        mStartPosition = startPosition;
        updatePagesScaleOffset();
        if (mDoublePageMode && mAdapter != null) {
            cancelAllAnimations();
            resetPairTransform();
            mGalleryView.requestFill();
        }
    }

    @Override
    public void onAttach(GalleryView.Adapter adapter) {
        AssertUtils.assertNull("The PagerLayoutManager is attached", mAdapter);
        AssertUtils.assertNotNull("The adapter is null", adapter);
        mAdapter = adapter;
        mDetectedSpreads.clear();
        // Reset parameters
        resetParameters();
    }

    private void removeProgress() {
        if (mProgress != null) {
            mGalleryView.removeComponent(mProgress);
            mProgress = null;
        }
    }

    private void removeErrorView() {
        if (mErrorView != null) {
            mGalleryView.removeComponent(mErrorView);
            mGalleryView.releaseErrorView(mErrorView);
            mErrorView = null;
            mErrorStr = null;
        }
    }

    private void removePage(@NonNull GalleryPageView page) {
        page.removeOnLoadedListener(this);
        page.getImageView().disableCustomPlace();
        mGalleryView.removeComponent(page);
        page.setVisibility(GLView.VISIBLE);
        page.setPagePosition(0);
        mAdapter.unbind(page);
        mGalleryView.releasePage(page);
    }

    private void removeAllPages() {
        mPendingPairRebind = false;
        mPendingCurrentPairReset = false;
        // Remove gallery view
        if (mPrevious != null) {
            removePage(mPrevious);
            mPrevious = null;
        }
        if (mCurrent != null) {
            removePage(mCurrent);
            mCurrent = null;
        }
        if (mNext != null) {
            removePage(mNext);
            mNext = null;
        }
        if (mPreviousSecondary != null) {
            removePage(mPreviousSecondary);
            mPreviousSecondary = null;
        }
        if (mCurrentSecondary != null) {
            removePage(mCurrentSecondary);
            mCurrentSecondary = null;
        }
        if (mNextSecondary != null) {
            removePage(mNextSecondary);
            mNextSecondary = null;
        }
    }

    @Override
    public GalleryView.Adapter onDetach() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", mAdapter);

        // Cancel all animations
        cancelAllAnimations();

        // Remove all view
        removeProgress();
        removeErrorView();
        removeAllPages();

        // Clear iterator
        GalleryView.Adapter adapter = mAdapter;
        mAdapter = null;

        return adapter;
    }

    private GalleryPageView getLeftPage() {
        return mMode == MODE_LEFT_TO_RIGHT ? mPrevious : mNext;
    }

    private GalleryPageView getRightPage() {
        return mMode == MODE_LEFT_TO_RIGHT ? mNext : mPrevious;
    }

    private GalleryPageView obtainPage() {
        GalleryPageView page = mGalleryView.obtainPage();
        page.setVisibility(GLView.VISIBLE);
        page.setPagePosition(0);
        page.addOnLoadedListener(this);
        page.getImageView().setScaleOffset(mScaleMode, mStartPosition, mScaleState.value);
        return page;
    }

    @Override
    public void onLoaded(GalleryPageView page) {
        if (mGalleryView == null)
            return;

        if (mDoublePageMode && mAdapter != null) {
            ImageView imageView = page.getImageView();
            int index = page.getIndex();
            if (index >= 0 && imageView.isLoaded()) {
                int w = imageView.getImageTexture().getWidth();
                int h = imageView.getImageTexture().getHeight();
                int size = mAdapter.size();
                int requestedIndex = size > 0 ? getRequestedIndex(size) : GalleryPageView.INVALID_INDEX;
                int oldPairStart = requestedIndex >= 0 ? getPairStart(requestedIndex)
                        : GalleryPageView.INVALID_INDEX;
                int oldPairSize = oldPairStart >= 0 ? getPairSize(oldPairStart) : 1;
                if (updateDetectedSpread(mDetectedSpreads, index, w, h)) {
                    mPendingPairRebind = true;

                    int newPairStart = requestedIndex >= 0 ? getPairStart(requestedIndex)
                            : GalleryPageView.INVALID_INDEX;
                    int newPairSize = newPairStart >= 0 ? getPairSize(newPairStart) : 1;
                    if (currentPairChanged(oldPairStart, oldPairSize, newPairStart, newPairSize)) {
                        mPendingCurrentPairReset = true;
                    }
                    mGalleryView.notifyPageStructureChanged();
                }
            }
        }

        mGalleryView.requestFill();
    }

    private void layoutPage(GalleryPageView page, int widthSpec, int heightSpec,
            int left, int right, int bottom) {
        Rect rect = mTempRect;
        page.getValidRect(rect);
        boolean oldValid = !rect.isEmpty();
        page.measure(widthSpec, heightSpec);
        page.layout(left, 0, right, bottom);
        page.getValidRect(rect);
        boolean newValid = !rect.isEmpty();
        if (!oldValid && newValid) {
            page.getImageView().setScaleOffset(mScaleMode, mStartPosition, mScaleState.value);
        }
    }

    private float calculateDoublePageRects(GalleryPageView primary, GalleryPageView secondary, boolean isRTL,
            android.graphics.RectF rectPrimary, android.graphics.RectF rectSecondary, float fixedScale) {
        ImageView primaryView = primary.getImageView();
        ImageView secondaryView = secondary != null ? secondary.getImageView() : null;
        if (isSpread(primary.getIndex()) || (secondary != null && isSpread(secondary.getIndex()))) {
            secondaryView = null;
        }
        int w1 = primaryView.isLoaded() ? primaryView.getImageTexture().getWidth() : 0;
        int h1 = primaryView.isLoaded() ? primaryView.getImageTexture().getHeight() : 0;
        int w2 = secondaryView != null && secondaryView.isLoaded() ? secondaryView.getImageTexture().getWidth() : 0;
        int h2 = secondaryView != null && secondaryView.isLoaded() ? secondaryView.getImageTexture().getHeight() : 0;
        DoublePageGeometry.layout(mPairLayoutValues, mGalleryView.getWidth(), mGalleryView.getHeight(),
                w1, h1, w2, h2, isRTL, mScaleMode, mStartPosition, fixedScale, mInterval);
        rectPrimary.set(mPairLayoutValues[0], mPairLayoutValues[1], mPairLayoutValues[2], mPairLayoutValues[3]);
        rectSecondary.set(mPairLayoutValues[4], mPairLayoutValues[5], mPairLayoutValues[6], mPairLayoutValues[7]);
        return mPairLayoutValues[DoublePageGeometry.SCALE];
    }

    private void updateDoublePageLayout() {
        if (!mDoublePageMode || mCurrent == null)
            return;

        ImageView primaryView = mCurrent.getImageView();
        mTempRectF1.set(mBaseRectPrimary);
        mTempRectF2.set(mBaseRectSecondary);
        float baseScale = calculateDoublePageRects(mCurrent, mCurrentSecondary,
                mMode == MODE_RIGHT_TO_LEFT, mBaseRectPrimary, mBaseRectSecondary, mScaleState.pairFixedScale);
        if (baseScale > 0) mPairBaseScale = baseScale;
        if (!mBaseRectPrimary.equals(mTempRectF1) || !mBaseRectSecondary.equals(mTempRectF2)) {
            mPageFling.cancel();
            mSmoothScaler.cancel();
            constrainPairPosition();
            if (mPairUserScaled && baseScale > 0) {
                mPairMatrix.getValues(mMatrixValues);
                mScaleState.value = mMatrixValues[android.graphics.Matrix.MSCALE_X] * mPairBaseScale;
            }
        }
        if (!mBaseRectPrimary.isEmpty()) {
            mPairMatrix.mapRect(mDstRectPrimary, mBaseRectPrimary);
            primaryView.setCustomPlace(mDstRectPrimary);
        } else {
            mDstRectPrimary.setEmpty();
            primaryView.disableCustomPlace();
        }
        if (mCurrentSecondary != null) {
            ImageView secondaryView = mCurrentSecondary.getImageView();
            if (!mBaseRectSecondary.isEmpty()) {
                mPairMatrix.mapRect(mDstRectSecondary, mBaseRectSecondary);
                secondaryView.setCustomPlace(mDstRectSecondary);
            } else {
                mDstRectSecondary.setEmpty();
                secondaryView.disableCustomPlace();
            }
        } else {
            mDstRectSecondary.setEmpty();
        }
        updatePagePairLayouts(mCurrent, mCurrentSecondary);
    }

    /**
     * Adjust double-page content position to stay within screen bounds.
     * Equivalent to ImageView.adjustPosition() for single-page mode.
     */
    private boolean getMappedPairBounds(android.graphics.RectF union) {
        union.setEmpty();
        if (!mBaseRectPrimary.isEmpty()) {
            mPairMatrix.mapRect(mDstRectPrimary, mBaseRectPrimary);
            union.set(mDstRectPrimary);
        }
        if (!mBaseRectSecondary.isEmpty()) {
            mPairMatrix.mapRect(mDstRectSecondary, mBaseRectSecondary);
            if (union.isEmpty()) union.set(mDstRectSecondary);
            else union.union(mDstRectSecondary);
        }
        return !union.isEmpty();
    }

    private boolean constrainPairPosition() {
        android.graphics.RectF union = mTempRectF;
        if (!getMappedPairBounds(union)) return false;
        float fixX = DoublePageGeometry.correction(union.left, union.right, mGalleryView.getWidth());
        float fixY = DoublePageGeometry.correction(union.top, union.bottom, mGalleryView.getHeight());
        if (fixX == 0 && fixY == 0) return false;
        mPairMatrix.postTranslate(fixX, fixY);
        return true;
    }

    private void adjustDoublePagePosition() {
        if (constrainPairPosition()) updateDoublePageLayout();
    }

    static final class PairLayoutState {
        final int primaryVisibility;
        final int primaryPagePosition;
        final int secondaryVisibility;
        final int secondaryPagePosition;
        final boolean bringPrimaryToFront;
        final boolean bringSecondaryToFront;

        PairLayoutState(int primaryVisibility, int primaryPagePosition,
                int secondaryVisibility, int secondaryPagePosition,
                boolean bringPrimaryToFront, boolean bringSecondaryToFront) {
            this.primaryVisibility = primaryVisibility;
            this.primaryPagePosition = primaryPagePosition;
            this.secondaryVisibility = secondaryVisibility;
            this.secondaryPagePosition = secondaryPagePosition;
            this.bringPrimaryToFront = bringPrimaryToFront;
            this.bringSecondaryToFront = bringSecondaryToFront;
        }
    }

    static PairLayoutState resolvePairLayoutState(
            boolean pLoaded, boolean pError,
            boolean sLoaded, boolean sError,
            boolean hasSecondary, boolean secondarySpread,
            boolean isRTL) {
        if (pLoaded && !sLoaded && hasSecondary) {
            int secVis = sError ? GLView.VISIBLE : GLView.GONE;
            int secPos = sError ? (isRTL ? 3 : 4) : -1;
            return new PairLayoutState(
                    GLView.VISIBLE, 0,
                    secVis, secPos,
                    true, sError);
        } else if (!pLoaded && sLoaded && hasSecondary) {
            int priVis = pError ? GLView.VISIBLE : GLView.GONE;
            int priPos = pError ? (isRTL ? 4 : 3) : -1;
            return new PairLayoutState(
                    priVis, priPos,
                    GLView.VISIBLE, 0,
                    pError, !pError);
        } else {
            int secVis = GLView.VISIBLE;
            if (hasSecondary) {
                secVis = secondarySpread ? GLView.GONE : GLView.VISIBLE;
            }
            return new PairLayoutState(
                    GLView.VISIBLE, -1,
                    secVis, -1,
                    false, false);
        }
    }

    private void applyPagePosition(GalleryPageView page, int position) {
        if (position < 0) return;
        page.setPagePosition(position);
        int width = page.getWidth();
        int height = page.getHeight();
        if (width > 0 && height > 0) {
            Rect bounds = page.bounds();
            page.measure(
                    GLView.MeasureSpec.makeMeasureSpec(width, GLView.MeasureSpec.EXACTLY),
                    GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.EXACTLY));
            page.layout(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
    }

    private void updatePagePairLayouts(GalleryPageView primary, GalleryPageView secondary) {
        if (primary == null)
            return;
        boolean pLoaded = primary.getImageView().isLoaded();
        boolean sLoaded = secondary != null && secondary.getImageView().isLoaded();
        int sIdx = secondary != null ? secondary.getIndex() : GalleryPageView.INVALID_INDEX;
        boolean secondarySpread = sIdx != GalleryPageView.INVALID_INDEX && isSpread(sIdx);
        PairLayoutState state = resolvePairLayoutState(
                pLoaded, primary.isError(),
                sLoaded, secondary != null && secondary.isError(),
                secondary != null, secondarySpread,
                mMode == MODE_RIGHT_TO_LEFT);

        primary.setVisibility(state.primaryVisibility);
        applyPagePosition(primary, state.primaryPagePosition);
        if (secondary != null) {
            secondary.setVisibility(state.secondaryVisibility);
            applyPagePosition(secondary, state.secondaryPagePosition);
        }
        if (state.bringPrimaryToFront && !state.bringSecondaryToFront) {
            mGalleryView.bringComponentToFront(primary);
        }
        if (state.bringSecondaryToFront && secondary != null) {
            mGalleryView.bringComponentToFront(secondary);
        }
    }

    // Helper method to apply unified seamless layout to any page pair (for
    // neighbors)
    private void applyUnifiedLayoutToPagePair(GalleryPageView primary, GalleryPageView secondary, boolean isRTL) {
        if (primary == null)
            return;

        ImageView primaryView = primary.getImageView();
        android.graphics.RectF rectPrimary = mTempRectF1;
        android.graphics.RectF rectSecondary = mTempRectF2;

        calculateDoublePageRects(primary, secondary,
                isRTL, rectPrimary, rectSecondary, mScaleState.value);

        // Apply to Views
        updatePagePairLayouts(primary, secondary);
        if (!rectPrimary.isEmpty()) primaryView.setCustomPlace(rectPrimary);
        else primaryView.disableCustomPlace();
        if (secondary != null) {
            if (secondary.getImageView().isLoaded() && rectSecondary.width() > 0) {
                secondary.getImageView().setCustomPlace(rectSecondary);
            } else {
                secondary.getImageView().disableCustomPlace();
            }
        }
    }

    @Override
    public void onFill() {
        GalleryView.Adapter adapter = mAdapter;
        GalleryView galleryView = mGalleryView;
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter);

        if (mPendingPairRebind) {
            int size = adapter.size();
            int requestedIndex = size > 0 ? getRequestedIndex(size) : GalleryPageView.INVALID_INDEX;
            boolean resetCurrentPair = mPendingCurrentPairReset;
            mPendingPairRebind = false;
            mPendingCurrentPairReset = false;
            if (resetCurrentPair) {
                cancelAllAnimations();
                removeAllPages();
                resetParameters();
            }
            if (requestedIndex >= 0) {
                mIndex = getPairStart(requestedIndex);
            }
        }

        int width = galleryView.getWidth();
        int height = galleryView.getHeight();
        int size = adapter.size();

        if (size == 0) { // Get empty, show error text
            String errorStr = galleryView.getEmptyStr();
            removeProgress();
            removeAllPages();
            if (mErrorView == null) {
                mErrorView = galleryView.obtainErrorView();
                galleryView.addComponent(mErrorView);
            }
            if (!errorStr.equals(mErrorStr)) {
                mErrorStr = errorStr;
                galleryView.bindErrorView(mErrorView, errorStr);
            }
            placeCenter(mErrorView);
            return;
        }

        removeProgress();
        removeErrorView();

        int index = mIndex;
        if (index < 0) {
            index = 0;
        } else if (index >= size) {
            index = size - 1;
        }
        if (mIndex != index) {
            mIndex = index;
            removeAllPages();
        }

        int widthSpec = GLView.MeasureSpec.makeMeasureSpec(width, GLView.MeasureSpec.EXACTLY);
        int heightSpec = GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.EXACTLY);
        boolean isRTL = mMode == MODE_RIGHT_TO_LEFT;

        if (mDoublePageMode) {
            index = getPairStart(index);
            mIndex = index;

            // Previous
            if (index > 0) {
                int previousIndex = getPairStart(index - 1);
                if (mPrevious == null) {
                    mPrevious = obtainPage();
                    galleryView.addComponent(mPrevious);
                    adapter.bind(mPrevious, previousIndex);
                } else if (mPrevious.getIndex() != previousIndex) {
                    removePage(mPrevious);
                    mPrevious = obtainPage();
                    galleryView.addComponent(mPrevious);
                    adapter.bind(mPrevious, previousIndex);
                }
                if (getPairSize(previousIndex) > 1) {
                    if (mPreviousSecondary == null) {
                        mPreviousSecondary = obtainPage();
                        galleryView.addComponent(mPreviousSecondary);
                        adapter.bind(mPreviousSecondary, previousIndex + 1);
                    } else if (mPreviousSecondary.getIndex() != previousIndex + 1) {
                        removePage(mPreviousSecondary);
                        mPreviousSecondary = obtainPage();
                        galleryView.addComponent(mPreviousSecondary);
                        adapter.bind(mPreviousSecondary, previousIndex + 1);
                    }
                } else if (mPreviousSecondary != null) {
                    removePage(mPreviousSecondary);
                    mPreviousSecondary = null;
                }
            } else {
                if (mPrevious != null) {
                    removePage(mPrevious);
                    mPrevious = null;
                }
                if (mPreviousSecondary != null) {
                    removePage(mPreviousSecondary);
                    mPreviousSecondary = null;
                }
            }

            // Current
            if (mCurrent == null) {
                mCurrent = obtainPage();
                galleryView.addComponent(mCurrent);
                adapter.bind(mCurrent, index);
            } else if (mCurrent.getIndex() != index) {
                // Index mismatch due to spread status change - rebind
                removePage(mCurrent);
                mCurrent = obtainPage();
                galleryView.addComponent(mCurrent);
                adapter.bind(mCurrent, index);
            }
            if (getPairSize(index) > 1) {
                if (mCurrentSecondary == null) {
                    mCurrentSecondary = obtainPage();
                    galleryView.addComponent(mCurrentSecondary);
                    adapter.bind(mCurrentSecondary, index + 1);
                } else if (mCurrentSecondary.getIndex() != index + 1) {
                    removePage(mCurrentSecondary);
                    mCurrentSecondary = obtainPage();
                    galleryView.addComponent(mCurrentSecondary);
                    adapter.bind(mCurrentSecondary, index + 1);
                }
            } else if (mCurrentSecondary != null) {
                removePage(mCurrentSecondary);
                mCurrentSecondary = null;
            }

            // Next
            int nextIndex = index + getPairSize(index);
            if (nextIndex < size) {
                if (mNext == null) {
                    mNext = obtainPage();
                    galleryView.addComponent(mNext);
                    adapter.bind(mNext, nextIndex);
                } else if (mNext.getIndex() != nextIndex) {
                    removePage(mNext);
                    mNext = obtainPage();
                    galleryView.addComponent(mNext);
                    adapter.bind(mNext, nextIndex);
                }
                if (getPairSize(nextIndex) > 1) {
                    if (mNextSecondary == null) {
                        mNextSecondary = obtainPage();
                        galleryView.addComponent(mNextSecondary);
                        adapter.bind(mNextSecondary, nextIndex + 1);
                    } else if (mNextSecondary.getIndex() != nextIndex + 1) {
                        removePage(mNextSecondary);
                        mNextSecondary = obtainPage();
                        galleryView.addComponent(mNextSecondary);
                        adapter.bind(mNextSecondary, nextIndex + 1);
                    }
                } else if (mNextSecondary != null) {
                    removePage(mNextSecondary);
                    mNextSecondary = null;
                }
            } else {
                if (mNext != null) {
                    removePage(mNext);
                    mNext = null;
                }
                if (mNextSecondary != null) {
                    removePage(mNextSecondary);
                    mNextSecondary = null;
                }
            }

            // Set page info positions to avoid overlap
            if (mCurrent != null)
                mCurrent.setPagePosition(getPairSize(index) > 1 ? (isRTL ? 2 : 1) : 0);
            if (mCurrentSecondary != null)
                mCurrentSecondary.setPagePosition(isRTL ? 1 : 2);

            if (mPrevious != null) {
                int prevIndex = getPairStart(index - 1);
                mPrevious.setPagePosition(getPairSize(prevIndex) > 1 ? (isRTL ? 2 : 1) : 0);
            }
            if (mPreviousSecondary != null)
                mPreviousSecondary.setPagePosition(isRTL ? 1 : 2);

            if (mNext != null) {
                mNext.setPagePosition(getPairSize(nextIndex) > 1 ? (isRTL ? 2 : 1) : 0);
            }
            if (mNextSecondary != null)
                mNextSecondary.setPagePosition(isRTL ? 1 : 2);

            // Layout!
            GalleryPageView leftPage = getLeftPage();
            GalleryPageView rightPage = getRightPage();
            int min = rightPage == null ? 0 : -width - mInterval + 1;
            int max = leftPage == null ? 0 : width + mInterval - 1;
            mOffset = MathUtils.clamp(mOffset, min, max);
            int offset = mOffset;

            // Current (Double Page Unified)
            if (mCurrent != null) {
                // We layout both views to FULL SCREEN
                layoutPage(mCurrent, widthSpec, heightSpec, offset, offset + width, height);
                if (mCurrentSecondary != null) {
                    layoutPage(mCurrentSecondary, widthSpec, heightSpec, offset, offset + width, height);
                }
                // Apply Unified Layout
                updateDoublePageLayout();
            }

            // Neighbors - use unified seamless layout
            int prevOffset = isRTL ? offset + width + mInterval : offset - width - mInterval;
            int nextOffset = isRTL ? offset - width - mInterval : offset + width + mInterval;

            // Previous
            if (mPrevious != null) {
                layoutPage(mPrevious, widthSpec, heightSpec, prevOffset, prevOffset + width, height);
                if (mPreviousSecondary != null) {
                    layoutPage(mPreviousSecondary, widthSpec, heightSpec, prevOffset, prevOffset + width, height);
                }
                applyUnifiedLayoutToPagePair(mPrevious, mPreviousSecondary, isRTL);
            }

            // Next
            if (mNext != null) {
                layoutPage(mNext, widthSpec, heightSpec, nextOffset, nextOffset + width, height);
                if (mNextSecondary != null) {
                    layoutPage(mNextSecondary, widthSpec, heightSpec, nextOffset, nextOffset + width, height);
                }
                applyUnifiedLayoutToPagePair(mNext, mNextSecondary, isRTL);
            }

        } else {
            // Single Page Mode
            if (mPreviousSecondary != null) {
                removePage(mPreviousSecondary);
                mPreviousSecondary = null;
            }
            if (mCurrentSecondary != null) {
                removePage(mCurrentSecondary);
                mCurrentSecondary = null;
            }
            if (mNextSecondary != null) {
                removePage(mNextSecondary);
                mNextSecondary = null;
            }

            if (mCurrent == null) {
                mCurrent = obtainPage();
                galleryView.addComponent(mCurrent);
                adapter.bind(mCurrent, index);
            }
            if (mPrevious == null && index > 0) {
                mPrevious = obtainPage();
                galleryView.addComponent(mPrevious);
                adapter.bind(mPrevious, index - 1);
            } else if (mPrevious != null && index == 0) {
                removePage(mPrevious);
                mPrevious = null;
            }
            if (mNext == null && index < size - 1) {
                mNext = obtainPage();
                galleryView.addComponent(mNext);
                adapter.bind(mNext, index + 1);
            } else if (mNext != null && index == size - 1) {
                removePage(mNext);
                mNext = null;
            }

            GalleryPageView leftPage = getLeftPage();
            GalleryPageView rightPage = getRightPage();
            int min = rightPage == null ? 0 : -width - mInterval + 1;
            int max = leftPage == null ? 0 : width + mInterval - 1;
            mOffset = MathUtils.clamp(mOffset, min, max);
            int offset = mOffset;

            if (mCurrent != null) {
                mCurrent.setPagePosition(0);
                layoutPage(mCurrent, widthSpec, heightSpec, offset, width + offset, height);
            }
            if (leftPage != null) {
                leftPage.setPagePosition(0);
                layoutPage(leftPage, widthSpec, heightSpec, -mInterval - width + offset, -mInterval + offset,
                        height);
            }
            if (rightPage != null) {
                rightPage.setPagePosition(0);
                layoutPage(rightPage, widthSpec, heightSpec, width + mInterval + offset,
                        width + mInterval + width + offset, height);
            }
        }
    }

    @Override
    public void onDown() {
        mStopAnimationFinger = cancelAllAnimations();
    }

    @Override
    public void onUp() {
        if (mCurrent == null) {
            return;
        }

        // Scroll
        if (mOffset != 0) {
            int width = mGalleryView.getWidth();
            int dx;
            if (mOffset >= mInterval && getLeftPage() != null) {
                dx = mOffset - width - mInterval;
            } else if (mOffset <= -mInterval && getRightPage() != null) {
                dx = mOffset + width + mInterval;
            } else {
                dx = mOffset;
            }
            final float pageDelta = 7 * (float) Math.abs(mOffset) / (width + mInterval);
            int duration = (int) ((pageDelta + 1) * 100);
            mSmoothScroller.startSmoothScroll(dx, duration);
        }
    }

    // Helper to find page under point since getIndexUnder returns index
    private GalleryPageView findPageUnder(float x, float y) {
        int index = getIndexUnder(x, y);
        return findPageByIndex(index);
    }

    private void pagePrevious(boolean preserveRequestedIndex) {
        if (mIndex <= 0) {
            return;
        }

        if (mDoublePageMode) {
            resetPairTransform();
            int jump = getPairSize(getPairStart(mIndex - 1));
            mIndex -= jump;
            if (mIndex < 0) {
                mIndex = 0;
            }
            mRequestedIndex = requestedIndexAfterTurn(mRequestedIndex, mIndex, preserveRequestedIndex);

            if (mNextSecondary != null) {
                removePage(mNextSecondary);
            }
            if (mNext != null) {
                removePage(mNext);
            }
            mNext = mCurrent;
            mNextSecondary = mCurrentSecondary;

            mCurrent = mPrevious;
            mCurrentSecondary = mPreviousSecondary;

            mPrevious = null;
            mPreviousSecondary = null;

            if (mIndex > 0) {
                // Determine previous pair
                int prevIndex = getPairStart(mIndex - 1);
                if (prevIndex >= 0) {
                    mPrevious = obtainPage();
                    mGalleryView.addComponent(mPrevious);
                    mAdapter.bind(mPrevious, prevIndex);

                    if (getPairSize(prevIndex) > 1) {
                        mPreviousSecondary = obtainPage();
                        mGalleryView.addComponent(mPreviousSecondary);
                        mAdapter.bind(mPreviousSecondary, prevIndex + 1);
                    }
                }
            }
        } else {
            mIndex--;
            mRequestedIndex = requestedIndexAfterTurn(mRequestedIndex, mIndex, preserveRequestedIndex);

            if (mNext != null) {
                removePage(mNext);
            }
            mNext = mCurrent;
            mCurrent = mPrevious;
            mPrevious = null;

            if (mIndex > 0) {
                mPrevious = obtainPage();
                mGalleryView.addComponent(mPrevious);
                mAdapter.bind(mPrevious, mIndex - 1);
            }
        }
    }

    private void pageNext(boolean preserveRequestedIndex) {
        GalleryView.Adapter adapter = mAdapter;
        int size = adapter.size();
        if (mIndex >= size - 1) {
            return;
        }

        if (mDoublePageMode) {
            resetPairTransform();
            int jump = getPairSize(mIndex);
            mIndex += jump;
            if (mIndex >= size) {
                mIndex = getPairStart(size - 1);
            }
            mRequestedIndex = requestedIndexAfterTurn(mRequestedIndex, mIndex, preserveRequestedIndex);

            // Check if we actually advanced?
            // To simplify: Just Re-Fill if logic is complex.
            // But let's support shifting for animation.

            if (mPrevious != null) {
                removePage(mPrevious);
            }
            if (mPreviousSecondary != null) {
                removePage(mPreviousSecondary);
            }

            mPrevious = mCurrent;
            mPreviousSecondary = mCurrentSecondary;

            mCurrent = mNext;
            mCurrentSecondary = mNextSecondary;
            mNext = null;
            mNextSecondary = null;

            if (mIndex + getPairSize(mIndex) < size) {
                int nextIndex = mIndex + getPairSize(mIndex);
                mNext = obtainPage();
                mGalleryView.addComponent(mNext);
                adapter.bind(mNext, nextIndex);

                if (nextIndex + 1 < size && getPairSize(nextIndex) > 1) {
                    mNextSecondary = obtainPage();
                    mGalleryView.addComponent(mNextSecondary);
                    adapter.bind(mNextSecondary, nextIndex + 1);
                }
            }
        } else {
            mIndex++;
            mRequestedIndex = requestedIndexAfterTurn(mRequestedIndex, mIndex, preserveRequestedIndex);

            if (mPrevious != null) {
                removePage(mPrevious);
            }
            mPrevious = mCurrent;
            mCurrent = mNext;
            mNext = null;

            if (mIndex < size - 1) {
                mNext = obtainPage();
                mGalleryView.addComponent(mNext);
                adapter.bind(mNext, mIndex + 1);
            }
        }
    }

    private void pageLeft() {
        if (mMode == MODE_LEFT_TO_RIGHT) {
            pagePrevious(false);
        } else {
            pageNext(false);
        }
    }

    private void pageRight() {
        if (mMode == MODE_LEFT_TO_RIGHT) {
            pageNext(false);
        } else {
            pagePrevious(false);
        }
    }

    private int scrollBetweenPages(int dx) {
        GalleryPageView leftPage = getLeftPage();
        GalleryPageView rightPage = getRightPage();
        int width = mGalleryView.getWidth();

        int remain;
        if (dx < 0) { // Try to show left
            int limit;
            if (leftPage == null) {
                limit = 0;
            } else {
                limit = width + mInterval;
            }

            if (dx > mOffset - limit) {
                remain = 0;
                mOffset -= dx;
            } else {
                // Go to left page if left page not null
                if (leftPage != null) {
                    pageLeft();
                }
                remain = dx + limit - mOffset;
                mOffset = 0;
            }
        } else { // Try to show right
            int limit;
            if (rightPage == null) {
                limit = 0;
            } else {
                limit = -width - mInterval;
            }

            if (dx < mOffset - limit) {
                remain = 0;
                mOffset -= dx;
            } else {
                // Go to right page if right page not null
                if (rightPage != null) {
                    pageRight();
                }
                remain = dx + limit - mOffset;
                mOffset = 0;
            }
        }

        return remain;
    }

    public void scrollInternal(float dx, float dy) {
        if (mCurrent == null) {
            return;
        }

        boolean needFill = false;
        boolean canImageScroll = true;
        int remainX = (int) dx;
        int remainY = (int) dy;

        if (mGalleryView.isFirstScroll()) {
            mCanScrollBetweenPages = Math.abs(dx) > Math.abs(dy) * 1.5;
        }

        while (remainX != 0 || remainY != 0) {
            if (mOffset == 0 && canImageScroll) {
                if (mDoublePageMode) {
                    android.graphics.RectF union = mTempRectF;
                    if (getMappedPairBounds(union)) {
                        mPairMatrix.postTranslate(-remainX, -remainY);
                        getMappedPairBounds(union);
                        int width = mGalleryView.getWidth();
                        int height = mGalleryView.getHeight();
                        float fixX = DoublePageGeometry.correction(union.left, union.right, width);
                        float fixY = DoublePageGeometry.correction(union.top, union.bottom, height);
                        boolean overflowsX = union.width() > width;
                        boolean overflowsY = union.height() > height;
                        mPairMatrix.postTranslate(fixX, fixY);
                        updateDoublePageLayout();
                        if (overflowsX) remainX = (int) fixX;
                        remainY = overflowsY ? (int) fixY : 0;
                    } else {
                        remainY = 0;
                    }
                } else {
                    ImageView image = mCurrent.getImageView();
                    // Single page mode might still need remainX update?
                    // Actually ImageView.scroll(int, int, int[]) updates mScrollRemain.
                    // Let's use a local array instead of field to be safe if it's really needed.
                    int[] remain = new int[2];
                    image.scroll(remainX, remainY, remain);
                    remainX = remain[0];
                    remainY = remain[1];
                }
                canImageScroll = false;
            } else if (remainX == 0 ||
                    (getLeftPage() == null && mOffset == 0 && remainX < 0) ||
                    (getRightPage() == null && mOffset == 0 && remainX > 0)) {
                // On edge
                remainX = 0;
                remainY = 0;
            } else if (mCanScrollBetweenPages) {
                remainX = scrollBetweenPages(remainX);
                canImageScroll = true;
                needFill = true;
            } else {
                remainX = 0;
                remainY = 0;
            }
        }

        if (needFill) {
            mGalleryView.requestFill();
        }
    }

    @Override
    public void onScroll(float dx, float dy, float totalX, float totalY, float x, float y) {
        scrollInternal(dx, dy);
    }

    @Override
    public void onFling(float velocityX, float velocityY) {
        if (mCurrent == null || mOffset != 0) {
            return;
        }

        if (mDoublePageMode) {
            android.graphics.RectF union = mTempRectF;
            int width = mGalleryView.getWidth();
            int height = mGalleryView.getHeight();
            if (!getMappedPairBounds(union) || !DoublePageGeometry.hasScrollableBounds(
                    union.left, union.top, union.right, union.bottom, width, height)) return;

            // Limits for TRANSLATION change
            // dx+ moves content right (swipe right), dx- moves content left (swipe left)
            // scrollInternal(dx, dy) uses postTranslate(-dx, -dy)
            // So to move content right, we pass negative dx to scrollInternal.
            // PageFling.onCalculate uses -offsetX.

            int minX = 0, maxX = 0, minY = 0, maxY = 0;
            if (union.width() > width) {
                minX = (int) (width - union.right);
                maxX = (int) (-union.left);
            }
            if (union.height() > height) {
                minY = (int) (height - union.bottom);
                maxY = (int) (-union.top);
            }

            if (minX == 0 && maxX == 0 && minY == 0 && maxY == 0) {
                return;
            }

            mPageFling.startFling((int) velocityX, minX, maxX, (int) velocityY, minY, maxY);
            return;
        }

        ImageView image = mCurrent.getImageView();
        if (!image.isLoaded() || !image.canFling()) return;
        mPageFling.startFling((int) velocityX, image.getMinDx(), image.getMaxDx(),
                (int) velocityY, image.getMinDy(), image.getMaxDy());
    }

    @Override
    public boolean canScale() {
        return mCurrent != null && mOffset == 0 && canScaleLoadedPage(mDoublePageMode,
                mCurrent.getImageView().isLoaded(),
                mCurrentSecondary != null && mCurrentSecondary.getImageView().isLoaded());
    }

    @Override
    public void onScale(float focusX, float focusY, float scale) {
        if (mDoublePageMode) {
            if (!canScale()) return;
            if (mBaseRectPrimary.isEmpty() && mBaseRectSecondary.isEmpty()) updateDoublePageLayout();
            if (mBaseRectPrimary.isEmpty() && mBaseRectSecondary.isEmpty()) return;
            mPairMatrix.getValues(mMatrixValues);
            float currentScale = mMatrixValues[android.graphics.Matrix.MSCALE_X];
            float targetScale = MathUtils.clamp(currentScale * scale,
                    SCALE_MIN / mPairBaseScale, SCALE_MAX / mPairBaseScale);
            scale = targetScale / currentScale;
            mPairUserScaled = true;
            mPairMatrix.postScale(scale, scale, focusX, focusY);
            updateDoublePageLayout();
            adjustDoublePagePosition();
            float[] values = mMatrixValues;
            mPairMatrix.getValues(values);
            mScaleState.value = values[android.graphics.Matrix.MSCALE_X] * mPairBaseScale;
            return;
        }

        GalleryPageView page = findPageUnder(focusX, focusY);
        if (page == null || !page.getImageView().isLoaded()) {
            // Fallback to mCurrent if focused page is invalid/null to avoid crash
            if (mCurrent == null || !mCurrent.getImageView().isLoaded())
                return;
            page = mCurrent;
        }

        page.getImageView().scale(focusX, focusY, scale);
        mScaleState.value = page.getImageView().getScale();
    }

    @Override
    public boolean onUpdateAnimation(long time) {
        boolean invalidate = mSmoothScroller.calculate(time);
        invalidate |= mPageFling.calculate(time);
        invalidate |= mSmoothScaler.calculate(time);
        if (invalidate) {
            mGalleryView.requestFill();
        }
        return invalidate;
    }

    @Override
    public void onDataChanged() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", mAdapter);

        // Cancel all animations
        cancelAllAnimations();
        // Remove all views
        removeProgress();
        removeErrorView();
        removeAllPages();
        mDetectedSpreads.clear();
        // Reset parameters
        resetParameters();
        mGalleryView.requestFill();
    }

    @Override
    public void onPageLeft() {
        GalleryView.Adapter adapter = mAdapter;
        if (adapter == null || adapter.size() <= 0 || mCurrent == null) {
            return;
        }

        int index;
        if (mMode == MODE_LEFT_TO_RIGHT) {
            index = mDoublePageMode ? getPairStart(mIndex - 1) : mIndex - 1;
        } else {
            index = mDoublePageMode ? mIndex + getPairSize(mIndex) : mIndex + 1;
        }

        if (index >= 0 && index < mAdapter.size()) {
            setCurrentIndex(index);
        }
    }

    @Override
    public void onPageRight() {
        GalleryView.Adapter adapter = mAdapter;
        if (adapter == null || adapter.size() <= 0 || mCurrent == null) {
            return;
        }

        int index;
        if (mMode == MODE_LEFT_TO_RIGHT) {
            index = mDoublePageMode ? mIndex + getPairSize(mIndex) : mIndex + 1;
        } else {
            index = mDoublePageMode ? getPairStart(mIndex - 1) : mIndex - 1;
        }

        if (index >= 0 && index < mAdapter.size()) {
            setCurrentIndex(index);
        }
    }

    @Override
    public boolean isTapOrPressDisable() {
        return mStopAnimationFinger;
    }

    @Override
    public GalleryPageView findPageByIndex(int index) {
        if (mCurrent != null && mCurrent.getIndex() == index) {
            return mCurrent;
        }
        if (mPrevious != null && mPrevious.getIndex() == index) {
            return mPrevious;
        }
        if (mNext != null && mNext.getIndex() == index) {
            return mNext;
        }
        if (mCurrentSecondary != null && mCurrentSecondary.getIndex() == index) {
            return mCurrentSecondary;
        }
        if (mPreviousSecondary != null && mPreviousSecondary.getIndex() == index) {
            return mPreviousSecondary;
        }
        if (mNextSecondary != null && mNextSecondary.getIndex() == index) {
            return mNextSecondary;
        }
        return null;
    }

    @Override
    public int getCurrentIndex() {
        if (mCurrent != null) {
            return mCurrent.getIndex();
        } else {
            return GalleryPageView.INVALID_INDEX;
        }
    }

    @Override
    public void setCurrentIndex(int index) {
        GalleryView galleryView = mGalleryView;
        int size = mAdapter.size();
        if (size <= 0) {
            return;
        }
        if (index < 0 || index >= size) {
            return;
        }
        mRequestedIndex = index;

        if (!mDoublePageMode && index == mIndex) {
            return;
        }

        if (mDoublePageMode) {
            // Align to start of pair
            index = getPairStart(index);
        }

        if (index == mIndex)
            return;

        boolean isConnectedJump;
        if (mDoublePageMode) {
            isConnectedJump = (index == mIndex + getPairSize(mIndex)
                    || (mIndex > 0 && index == getPairStart(mIndex - 1)));
        } else {
            isConnectedJump = (index == mIndex - 1 || index == mIndex + 1);
        }

        cancelAllAnimations();
        resetParameters();

        if (isConnectedJump && mCurrent != null) {
            if (index < mIndex) {
                pagePrevious(true);
            } else {
                pageNext(true);
            }
        } else {
            mIndex = index;
            removeProgress();
            removeErrorView();
            removeAllPages();
        }
        galleryView.requestFill();
    }

    @Override
    public int getIndexUnder(float x, float y) {
        if (mDoublePageMode) {
            if (mCurrent != null) {
                float localX = x - mCurrent.bounds().left;
                float localY = y - mCurrent.bounds().top;
                if (mDstRectPrimary.contains(localX, localY)) {
                    return mCurrent.getIndex();
                }
                if (mCurrentSecondary != null && mDstRectSecondary.contains(localX, localY)) {
                    return mCurrentSecondary.getIndex();
                }
            }
            // In double page mode, we don't care about neighbors or raw bounds
            return GalleryPageView.INVALID_INDEX;
        }

        int intX = (int) x;
        int intY = (int) y;
        if (mCurrent != null && mCurrent.bounds().contains(intX, intY)) {
            return mCurrent.getIndex();
        } else if (mPrevious != null && mPrevious.bounds().contains(intX, intY)) {
            return mPrevious.getIndex();
        } else if (mNext != null && mNext.bounds().contains(intX, intY)) {
            return mNext.getIndex();
        } else {
            return GalleryPageView.INVALID_INDEX;
        }
    }

    public void onDoubleTapConfirmed(float x, float y) {
        if (mDoublePageMode) {
            float[] values = mMatrixValues;
            mPairMatrix.getValues(values);
            float currentScale = values[android.graphics.Matrix.MSCALE_X];

            // Guard: base rects must be calculated
            if (mBaseRectPrimary.isEmpty() && mBaseRectSecondary.isEmpty()) {
                return;
            }

            // Build scale levels matching single-page behavior:
            // [1.0, fitWidth, fitHeight, max(fitW,fitH)*2]
            int width = mGalleryView.getWidth();
            int height = mGalleryView.getHeight();
            android.graphics.RectF baseUnion = mTempRectF;
            baseUnion.set(mBaseRectPrimary);
            if (baseUnion.isEmpty()) baseUnion.set(mBaseRectSecondary);
            else if (!mBaseRectSecondary.isEmpty()) baseUnion.union(mBaseRectSecondary);
            float totalW = baseUnion.width();
            float totalH = baseUnion.height();
            float fitW = totalW > 0 ? (float) width / totalW : 1.0f;
            float fitH = totalH > 0 ? (float) height / totalH : 1.0f;
            // Snap fit values near 1.0 to avoid near-duplicate scale levels.
            if (Math.abs(fitW - 1.0f) < 0.05f) fitW = 1.0f;
            if (Math.abs(fitH - 1.0f) < 0.05f) fitH = 1.0f;
            float maxFit = Math.max(fitW, fitH);

            float[] raw = new float[] {
                    MathUtils.clamp(1.0f / mPairBaseScale, SCALE_MIN / mPairBaseScale, SCALE_MAX / mPairBaseScale),
                    MathUtils.clamp(fitW, SCALE_MIN / mPairBaseScale, SCALE_MAX / mPairBaseScale),
                    MathUtils.clamp(fitH, SCALE_MIN / mPairBaseScale, SCALE_MAX / mPairBaseScale),
                    MathUtils.clamp(maxFit * 2, SCALE_MIN / mPairBaseScale, SCALE_MAX / mPairBaseScale)
            };
            Arrays.sort(raw);
            // Deduplicate near-identical values
            int count = 1;
            for (int i = 1; i < 4; i++) {
                if (raw[i] - raw[count - 1] > 0.01f) {
                    raw[count++] = raw[i];
                }
            }
            float[] scales = Arrays.copyOf(raw, count);

            // Find next scale level (same logic as single-page)
            float endScale = scales[0];
            for (float value : scales) {
                if (currentScale < value - 0.01f) {
                    endScale = value;
                    break;
                }
            }

            if (Math.abs(endScale - currentScale) < 0.01f) {
                return;
            }

            mSmoothScaler.startSmoothScaler(x, y, currentScale, endScale, 300, null);
            return;
        }

        int index = getIndexUnder(x, y);
        GalleryPageView page = findPageByIndex(index);

        if (page == null || !page.getImageView().isLoaded()) {
            return;
        }

        float[] scales = new float[4];
        ImageView image = page.getImageView();
        image.getScaleDefault(scales);
        float scale = image.getScale();
        float endScale = scales[0];
        for (float value : scales) {
            if (scale < value - 0.01f) {
                endScale = value;
                break;
            }
        }

        mSmoothScaler.startSmoothScaler(x, y, scale, endScale, 300, page);
    }

    @Override
    int getInternalCurrentIndex() {
        if (mAdapter != null && mAdapter.size() > 0) {
            return getRequestedIndex(mAdapter.size());
        }
        int currentIndex = getCurrentIndex();
        if (currentIndex == GalleryPageView.INVALID_INDEX) {
            currentIndex = mIndex;
        }
        return currentIndex;
    }

    @IntDef({ MODE_LEFT_TO_RIGHT, MODE_RIGHT_TO_LEFT })
    @Retention(RetentionPolicy.SOURCE)
    private @interface Mode {
    }

    private class SmoothScroller extends Animation {
        private int mDx;
        private int mLastX;

        public SmoothScroller() {
            setInterpolator(SMOOTH_SCROLLER_INTERPOLATOR);
        }

        public void startSmoothScroll(int dx, int duration) {
            mDx = dx;
            mLastX = 0;
            setDuration(duration);
            start();
            mGalleryView.invalidate();
        }

        @Override
        protected void onCalculate(float progress) {
            int x = (int) (mDx * progress);
            int offsetX = x - mLastX;
            while (offsetX != 0) {
                int oldOffsetX = offsetX;
                offsetX = scrollBetweenPages(offsetX);
                // Avoid loop infinitely
                if (offsetX == oldOffsetX) {
                    break;
                } else {
                    mGalleryView.requestFill();
                }
            }
            mLastX = x;
        }
    }

    private class PageFling extends Fling {
        private int mDx;
        private int mDy;
        private int mLastX;
        private int mLastY;

        public PageFling(Context context) {
            super(context);
        }

        public void startFling(int velocityX, int minX, int maxX,
                int velocityY, int minY, int maxY) {
            mDx = (int) (getSplineFlingDistance(velocityX) * Math.signum(velocityX));
            mDy = (int) (getSplineFlingDistance(velocityY) * Math.signum(velocityY));
            mLastX = 0;
            mLastY = 0;
            int durationX = getSplineFlingDuration(velocityX);
            int durationY = getSplineFlingDuration(velocityY);

            if (mDx < minX) {
                durationX = adjustDuration(mDx, minX, durationX);
                mDx = minX;
            }
            if (mDx > maxX) {
                durationX = adjustDuration(mDx, maxX, durationX);
                mDx = maxX;
            }
            if (mDy < minY) {
                durationY = adjustDuration(mDy, minY, durationY);
                mDy = minY;
            }
            if (mDy > maxY) {
                durationY = adjustDuration(mDy, maxY, durationY);
                mDy = maxY;
            }

            if (mDx == 0 && mDy == 0) {
                return;
            }

            setDuration(Math.max(durationX, durationY));
            start();
            mGalleryView.invalidate();
        }

        @Override
        protected void onCalculate(float progress) {
            int x = (int) (mDx * progress);
            int y = (int) (mDy * progress);
            int offsetX = x - mLastX;
            int offsetY = y - mLastY;
            if (offsetX != 0 || offsetY != 0) {
                if (mDoublePageMode) {
                    scrollInternal(-offsetX, -offsetY);
                } else if (mCurrent != null) {
                    int[] remain = new int[2];
                    mCurrent.getImageView().scroll(-offsetX, -offsetY, remain);
                }
            }
            mLastX = x;
            mLastY = y;
        }
    }

    private class SmoothScaler extends Animation {
        private float mFocusX;
        private float mFocusY;
        private float mStartScale;
        private float mEndScale;
        private float mLastScale;
        private GalleryPageView mTarget;

        public SmoothScaler() {
            setInterpolator(AnimationUtils.FAST_SLOW_INTERPOLATOR);
        }

        public void startSmoothScaler(float focusX, float focusY,
                float startScale, float endScale, int duration, GalleryPageView target) {
            mFocusX = focusX;
            mFocusY = focusY;
            mStartScale = startScale;
            mEndScale = endScale;
            mLastScale = startScale;
            // Target is optional for Double Page Mode
            mTarget = target;
            setDuration(duration);
            start();
            mGalleryView.invalidate();
        }

        @Override
        protected void onCalculate(float progress) {
            float scale = MathUtils.lerp(mStartScale, mEndScale, progress);

            if (mDoublePageMode) {
                float dScale = scale / mLastScale;
                mPairUserScaled = true;
                mPairMatrix.postScale(dScale, dScale, mFocusX, mFocusY);
                updateDoublePageLayout();
                adjustDoublePagePosition();
                mLastScale = scale;
                mScaleState.value = scale * mPairBaseScale;
                return;
            }

            if (mTarget == null) {
                return;
            }

            mTarget.getImageView().scale(mFocusX, mFocusY, scale / mLastScale);
            mLastScale = scale;
            mScaleState.value = scale;
        }
    }
}
