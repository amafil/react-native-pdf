/**
 * Copyright (c) 2017-present, Wonday (@wonday.org)
 * All rights reserved.
 *
 * This source code is licensed under the MIT-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

package org.wonday.pdf;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.facebook.infer.annotation.Assertions;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReadableArray;
import com.facebook.react.module.annotations.ReactModule;
import com.facebook.react.uimanager.SimpleViewManager;
import com.facebook.react.uimanager.ThemedReactContext;
import com.facebook.react.uimanager.annotations.ReactProp;

import com.facebook.react.uimanager.ViewManagerDelegate;
import com.facebook.react.viewmanagers.RNPDFPdfViewManagerDelegate;
import com.facebook.react.viewmanagers.RNPDFPdfViewManagerInterface;

@ReactModule(name = PdfManager.REACT_CLASS)
public class PdfManager extends SimpleViewManager<PdfView> implements RNPDFPdfViewManagerInterface<PdfView> {
    public static final String REACT_CLASS = "RNPDFPdfView";
    private Context context;
    private final ViewManagerDelegate<PdfView> mDelegate;

    @Nullable
    @Override
    protected ViewManagerDelegate<PdfView> getDelegate() {
        return mDelegate;
    }

    public PdfManager() {
        mDelegate = new RNPDFPdfViewManagerDelegate<>(this);
    }

    public PdfManager(ReactApplicationContext reactContext){
        this.context = reactContext;
        mDelegate = new RNPDFPdfViewManagerDelegate<>(this);
    }

    @Override
    public String getName() {
        return REACT_CLASS;
    }

    @Override
    public PdfView createViewInstance(ThemedReactContext context) {
        return new PdfView(context,null);
    }

    @Override
    public void onDropViewInstance(PdfView pdfView) {
        pdfView.cleanup();
        super.onDropViewInstance(pdfView);
    }

    @ReactProp(name = "path")
    public void setPath(PdfView pdfView, String path) {
        pdfView.setPath(path);
        if (path != null && !path.isEmpty()) {
            // Fabric has been observed to skip the first draw on Android new architecture.
            // Posting the render when the resolved file path arrives avoids the blank-view state.
            pdfView.post(pdfView::drawPdf);
        }
    }

    // page start from 1
    @ReactProp(name = "page")
    public void setPage(PdfView pdfView, int page) {
        pdfView.setPage(page);
    }

    @ReactProp(name = "scale")
    public void setScale(PdfView pdfView, float scale) {
        pdfView.setScale(scale);
    }

    @ReactProp(name = "minScale")
    public void setMinScale(PdfView pdfView, float minScale) {
        pdfView.setMinScale(minScale);
    }

    @ReactProp(name = "maxScale")
    public void setMaxScale(PdfView pdfView, float maxScale) {
        pdfView.setMaxScale(maxScale);
    }

    @ReactProp(name = "horizontal")
    public void setHorizontal(PdfView pdfView, boolean horizontal) {
        pdfView.setHorizontal(horizontal);
    }

    @Override
    public void setShowsHorizontalScrollIndicator(PdfView view, boolean value) {
        // NOOP on Android
    }

	@Override
    public void setShowsVerticalScrollIndicator(PdfView view, boolean value) {
        // NOOP on Android
    }

    @Override
    public void setDirectionalLockEnabled(PdfView view, boolean value) {
        // NOOP on Android
    }

    @ReactProp(name = "enableRTL")
    public void setEnableRTL(PdfView view, boolean enableRTL) {
        view.setEnableRTL(enableRTL);
    }

    @ReactProp(name = "scrollEnabled")
    public void setScrollEnabled(PdfView view, boolean scrollEnabled) {
        view.setScrollEnabled(scrollEnabled);
    }

    @ReactProp(name = "spacing")
    public void setSpacing(PdfView pdfView, int spacing) {
        pdfView.setSpacing(spacing);
    }

    @ReactProp(name = "password")
    public void setPassword(PdfView pdfView, String password) {
        pdfView.setPassword(password);
    }

    @ReactProp(name = "enableAntialiasing")
    public void setEnableAntialiasing(PdfView pdfView, boolean enableAntialiasing) {
        pdfView.setEnableAntialiasing(enableAntialiasing);
    }

    @ReactProp(name = "enableAnnotationRendering")
    public void setEnableAnnotationRendering(PdfView pdfView, boolean enableAnnotationRendering) {
        pdfView.setEnableAnnotationRendering(enableAnnotationRendering);
    }

    @ReactProp(name = "enableDoubleTapZoom")
    public void setEnableDoubleTapZoom(PdfView pdfView, boolean enableDoubleTap) {
        pdfView.setEnableDoubleTapZoom(enableDoubleTap);
    }

    @ReactProp(name = "annotations")
    public void setAnnotations(PdfView pdfView, @Nullable String annotations) {
        pdfView.setAnnotations(annotations);
    }

    @ReactProp(name = "annotationMode")
    public void setAnnotationMode(PdfView pdfView, boolean annotationMode) {
        pdfView.setAnnotationMode(annotationMode);
    }

    @ReactProp(name = "annotationTool")
    public void setAnnotationTool(PdfView pdfView, @Nullable String annotationTool) {
        pdfView.setAnnotationTool(annotationTool);
    }

    @ReactProp(name = "annotationEditable")
    public void setAnnotationEditable(PdfView pdfView, boolean annotationEditable) {
        pdfView.setAnnotationEditable(annotationEditable);
    }

    @ReactProp(name = "annotationIdMode")
    public void setAnnotationIdMode(PdfView pdfView, @Nullable String annotationIdMode) {
        pdfView.setAnnotationIdMode(annotationIdMode);
    }

    @ReactProp(name = "annotationInkColor")
    public void setAnnotationInkColor(PdfView pdfView, @Nullable String annotationInkColor) {
        pdfView.setAnnotationInkColor(annotationInkColor);
    }

    @ReactProp(name = "annotationInkThickness")
    public void setAnnotationInkThickness(PdfView pdfView, float annotationInkThickness) {
        pdfView.setAnnotationInkThickness(annotationInkThickness);
    }

    @ReactProp(name = "annotationEraserRadius")
    public void setAnnotationEraserRadius(PdfView pdfView, float annotationEraserRadius) {
        pdfView.setAnnotationEraserRadius(annotationEraserRadius);
    }

    @ReactProp(name = "enablePaging")
    public void setEnablePaging(PdfView pdfView, boolean enablePaging) {
        pdfView.setEnablePaging(enablePaging);
    }

    @ReactProp(name = "fitPolicy")
    public void setFitPolicy(PdfView pdfView, int fitPolicy) {
        pdfView.setFitPolicy(fitPolicy);
    }

    @ReactProp(name = "singlePage")
    public void setSinglePage(PdfView pdfView, boolean singlePage) {
        pdfView.setSinglePage(singlePage);
    }

    // It seems funny, but this method is called through delegate on Paper, but on Fabric we need to
    // use `receiveCommand` method and call this one there
    @Override
    public void setNativePage(PdfView view, int page) {
        view.setPage(page);
    }

    @Override
    public void startNativeAutoScroll(PdfView view, double pixels, double resumeDelay) {
        view.startAutoScroll((float) pixels, (long) resumeDelay);
    }

    @Override
    public void stopNativeAutoScroll(PdfView view) {
        view.stopAutoScroll();
    }

    @Override
    public void receiveCommand(@NonNull PdfView root, String commandId, @androidx.annotation.Nullable ReadableArray args) {
        Assertions.assertNotNull(root);
        if ("setNativePage".equals(commandId)) {
            Assertions.assertNotNull(args);
            assert args != null;
            setNativePage(root, args.getInt(0));
        } else if ("startNativeAutoScroll".equals(commandId)) {
            Assertions.assertNotNull(args);
            assert args != null;
            startNativeAutoScroll(root, args.getDouble(0), args.getDouble(1));
        } else if ("stopNativeAutoScroll".equals(commandId)) {
            stopNativeAutoScroll(root);
        } else if ("saveAnnotations".equals(commandId)) {
            saveAnnotations(root);
        } else if ("deleteSelectedAnnotation".equals(commandId)) {
            deleteSelectedAnnotation(root);
        } else if ("undoLastInkStroke".equals(commandId)) {
            undoLastInkStroke(root);
        } else if ("deleteAllAnnotations".equals(commandId)) {
            deleteAllAnnotations(root);
        }
    }

    @Override
    public void saveAnnotations(PdfView view) {
        view.saveAnnotations();
    }

    @Override
    public void deleteSelectedAnnotation(PdfView view) {
        view.deleteSelectedAnnotation();
    }

    @Override
    public void undoLastInkStroke(PdfView view) {
        view.undoLastInkStroke();
    }

    @Override
    public void deleteAllAnnotations(PdfView view) {
        view.deleteAllAnnotations();
    }

    @Override
    public void onAfterUpdateTransaction(PdfView pdfView) {
        super.onAfterUpdateTransaction(pdfView);
        if (pdfView != null) {
            pdfView.post(pdfView::drawPdf);
        }
    }

}
