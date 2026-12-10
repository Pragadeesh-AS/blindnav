# BlindNav AI – Model Card (`EfficientDet-Lite0`)

## 1. Model Identity & Provenance
- **Model Name:** EfficientDet-Lite0 (Object Detection, Int8 Quantized)
- **Framework:** MediaPipe Tasks Vision (`com.google.mediapipe:tasks-vision:0.10.14`)
- **Bundled Asset Path:** `app/src/main/assets/models/efficientdet_lite0.tflite`
- **Official Source URL:** `https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/latest/efficientdet_lite0.tflite`
- **License:** Apache License 2.0 (Google / TensorFlow Model Garden & MediaPipe Models)
- **File Size:** `4,602,795` bytes (~4.39 MB)
- **SHA-256 Checksum:** `0720BF247BD76E6594EA28FA9C6F7C5242BE774818997DBBEFFC4DA460C723BB`
- **Offline Requirement:** Bundled directly inside the APK (`noCompress += "tflite"`). Requires **zero** internet connectivity during initialization or inference.

## 2. Technical Specifications & Metadata
- **Architecture:** EfficientDet-Lite0 with BiFPN + EfficientNet-Lite0 backbone and embedded MediaPipe TFLite metadata (`labels.txt`).
- **Input Tensor:** `[1, 320, 320, 3]` `uint8` RGB.
- **Output Tensors:** `StatefulPartitionedCall:1` (`[1, 19206, 90] float32` class scores) and `StatefulPartitionedCall:0` (`[1, 19206, 4] float32` box coordinates), post-processed on-device by MediaPipe's `ObjectDetector` calculator graph.
- **Supported Native ABIs (MediaPipe `0.10.14`):** `arm64-v8a`, `armeabi-v7a`, `x86` (`x86_64` is not distributed in MediaPipe `0.10.14` prebuilt Maven AARs).
- **Default Runtime Delegate:** CPU (`Delegate.CPU`) for reliable execution across devices, with optional GPU acceleration (`Delegate.GPU`) and automatic CPU fallback if GPU initialization fails.
- **Default Confidence Threshold:** `0.50` (user-configurable from `0.25` to `0.85` in Settings).
- **Execution Modes:**
  - `RunningMode.LIVE_STREAM` (`detectAsync`) for non-blocking live CameraX `ImageAnalysis` streams.
  - `RunningMode.IMAGE` (`detect`) for deterministic static image evaluation and testing.

## 3. Supported Classes (80 COCO Categories)
Verified directly from the embedded `labels.txt` archive inside `efficientdet_lite0.tflite` (`90` labelmap entries, `80` valid object classes):
- **People & Animals:** `person`, `bird`, `cat`, `dog`, `horse`, `sheep`, `cow`, `elephant`, `bear`, `zebra`, `giraffe`
- **Vehicles & Street:** `bicycle`, `car`, `motorcycle`, `airplane`, `bus`, `train`, `truck`, `boat`, `traffic light`, `fire hydrant`, `stop sign`, `parking meter`, `bench`
- **Household & Indoor Objects:** `chair`, `couch`, `potted plant`, `bed`, `dining table`, `toilet`, `tv`, `laptop`, `mouse`, `remote`, `keyboard`, `cell phone`, `microwave`, `oven`, `toaster`, `sink`, `refrigerator`, `book`, `clock`, `vase`, `scissors`, `teddy bear`, `hair drier`, `toothbrush`
- **Personal Accessories & Kitchen:** `backpack`, `umbrella`, `handbag`, `tie`, `suitcase`, `bottle`, `wine glass`, `cup`, `fork`, `knife`, `spoon`, `bowl`
- **Sports & Food:** `frisbee`, `skis`, `snowboard`, `sports ball`, `kite`, `baseball bat`, `baseball glove`, `skateboard`, `surfboard`, `tennis racket`, `banana`, `apple`, `sandwich`, `orange`, `broccoli`, `carrot`, `hot dog`, `pizza`, `donut`, `cake`

## 4. Sample Image Verification
Verified directly against the bundled `app/src/main/assets/models/efficientdet_lite0.tflite` binary using TensorFlow Lite XNNPACK CPU delegate (`2.21.0`) on the bundled official sample images in `app/src/androidTest/assets/sample_images/`:
- `grace_hopper.jpg` (`46.2 ms`): detected `person` (`0.977`), `tie` (`0.523`)
- `cat_and_dog.jpg` (`55.4 ms`): detected `dog` (`0.879`), `cat` (`0.789`)

## 5. Intended Use & Safety Limitations
- **Intended Use:** Provide supplementary audio and haptic spatial awareness (`Left`, `Ahead`, `Right`, plus heuristic proximity cues `very close`, `nearby`, `in the distance`) for blind and visually impaired users.
- **Critical Limitations:**
  - **Not a primary mobility aid:** Never replaces a white cane, guide dog, human guide, or mobility training.
  - **2D bounding-box heuristic only:** Proximity urgency is derived from 2D bounding-box frame coverage and class priority, **not** true metric depth (no LiDAR/stereo).
  - **Out-of-distribution hazards:** COCO does **not** include stairs, curb drop-offs, potholes, uneven pavement, low-hanging branches, wet floors, or transparent glass doors.
  - **Environmental factors:** Motion blur, very low light, occlusion, or unusual camera angles reduce detection recall.

## 6. Experimental Relative Depth Preview (MiDaS v2.1 Small)

- **Enable:** In Object Detection, open the detection menu and choose **Show relative depth**. The preview is off by default.
- **Model:** [Official MiDaS v2.1 mobile TFLite release](https://github.com/isl-org/MiDaS/releases/download/v2_1/model_opt.tflite), bundled as [midas_v21_small.tflite](app/src/main/assets/models/midas_v21_small.tflite). [MIT license](app/src/main/assets/models/midas_LICENSE.txt).
- **Asset:** 66,338,288 bytes; SHA-256 `93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd`.
- **Runtime:** Offline CPU inference. Samples the same camera feed as object detection at most once per second. Input is 256 × 256 RGB; output is a relative inverse-depth map.
- **Interpretation:** Brighter areas are estimated to be nearer in the sampled frame. Brightness is scaled per frame and cannot be compared across frames or converted to meters. The preview does not feed obstacle announcements, haptics, or route guidance.
