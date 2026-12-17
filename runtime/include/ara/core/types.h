// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
// ara::core containers, futures and instance specifier (SWS Core subset).
#ifndef ARA_CORE_TYPES_H_
#define ARA_CORE_TYPES_H_

#include <array>
#include <cstddef>
#include <future>
#include <string>
#include <utility>
#include <vector>

#include "ara/core/result.h"

namespace ara {
namespace core {

using String = std::string;
template <typename T>
using Vector = std::vector<T>;
template <typename T, std::size_t N>
using Array = std::array<T, N>;

/// Future carrying a Result (SWS Core Future subset, no exceptions).
template <typename T>
class Future final {
 public:
  Future() = default;
  explicit Future(std::future<Result<T>>&& f) : future_(std::move(f)) {}

  /// Blocks until the value or error is available.
  Result<T> GetResult() { return future_.get(); }
  bool valid() const noexcept { return future_.valid(); }
  void wait() const { future_.wait(); }

 private:
  std::future<Result<T>> future_;
};

/// Promise producing a Future.
template <typename T>
class Promise final {
 public:
  Future<T> get_future() { return Future<T>(promise_.get_future()); }
  void set_value(const T& value) { promise_.set_value(Result<T>(value)); }
  void SetError(const ErrorCode& error) { promise_.set_value(Result<T>(error)); }
  void SetResult(const Result<T>& result) { promise_.set_value(result); }

 private:
  std::promise<Result<T>> promise_;
};

template <>
class Promise<void> final {
 public:
  Future<void> get_future() { return Future<void>(promise_.get_future()); }
  void set_value() { promise_.set_value(Result<void>()); }
  void SetError(const ErrorCode& error) { promise_.set_value(Result<void>(error)); }
  void SetResult(const Result<void>& result) { promise_.set_value(result); }

 private:
  std::promise<Result<void>> promise_;
};

/// Helper returning a ready future.
template <typename T>
Future<T> MakeReadyFuture(const T& value) {
  Promise<T> p;
  p.set_value(value);
  return p.get_future();
}

inline Future<void> MakeReadyFuture() {
  Promise<void> p;
  p.set_value();
  return p.get_future();
}

/// Path of a port prototype in the model: "Executable/RootComponent/Port".
class InstanceSpecifier final {
 public:
  explicit InstanceSpecifier(String path) : path_(std::move(path)) {}
  const String& ToString() const noexcept { return path_; }
  bool operator==(const InstanceSpecifier& other) const noexcept { return path_ == other.path_; }
  bool operator<(const InstanceSpecifier& other) const noexcept { return path_ < other.path_; }

 private:
  String path_;
};

}  // namespace core
}  // namespace ara

#endif  // ARA_CORE_TYPES_H_
