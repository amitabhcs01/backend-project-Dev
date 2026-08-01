import { useState, useRef, useEffect } from 'react';
import { 
  Radar, 
  RadarChart, 
  PolarGrid, 
  PolarAngleAxis, 
  PolarRadiusAxis, 
  ResponsiveContainer 
} from 'recharts';

const API_BASE_URL = window.location.port === '8080' ? window.location.origin : 'http://localhost:8080';

function App() {
  // Navigation & Toggle States
  const [searchTab, setSearchTab] = useState('email'); // 'email' or 'resume'
  const [dashboardTab, setDashboardTab] = useState('screening'); // 'screening' or 'profiles' or 'share'
  const [step, setStep] = useState(0); // 0: Input, 1: Loading, 2: Dashboard

  // Input States
  const [file, setFile] = useState(null);
  const [directEmail, setDirectEmail] = useState('');
  const [parsedName, setParsedName] = useState('');
  const [parsedEmail, setParsedEmail] = useState('');
  const [rawTextLength, setRawTextLength] = useState(0);

  // Loading States
  const [parsingLoading, setParsingLoading] = useState(false);
  const [parseProgress, setParseProgress] = useState(0);
  const [discoveryLoading, setDiscoveryLoading] = useState(false);

  // Output States
  const [discoveryData, setDiscoveryData] = useState(null);
  const [evaluationResult, setEvaluationResult] = useState(null);
  const [evaluationLoading, setEvaluationLoading] = useState(false);
  const [error, setError] = useState(null);

  // Hackathon Dev Toggle: Failure Simulator
  const [simulateFailure, setSimulateFailure] = useState(''); // 'leetcode', 'codeforces', etc.

  // Hackathon Toggle: Fairness Audit Toggle
  const [isFairnessEnabled, setIsFairnessEnabled] = useState(false);

  // Share Consent Link State
  const [copiedConsentLink, setCopiedConsentLink] = useState(false);

  // Recruiter Job Criteria Form States
  const [role, setRole] = useState('Backend Engineer');
  const [minGithubRepos, setMinGithubRepos] = useState(5);
  const [minGithubStars, setMinGithubStars] = useState(10);
  const [minLeetcodeSolved, setMinLeetcodeSolved] = useState(150);
  const [minCodeforcesRating, setMinCodeforcesRating] = useState(1200);
  const [weights, setWeights] = useState({
    github: 0.4,
    leetcode: 0.3,
    codeforces: 0.2,
    hackerrank: 0.1
  });

  const fileInputRef = useRef(null);

  // Email Validation Helper
  const isValidEmail = (email) => {
    const regex = /^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,7}$/;
    return regex.test(email);
  };

  // Drag & Drop / File select logic
  const handleDragOver = (e) => e.preventDefault();
  const handleDrop = (e) => {
    e.preventDefault();
    const droppedFile = e.dataTransfer.files[0];
    if (droppedFile) uploadAndParseResume(droppedFile);
  };
  const handleFileSelect = (e) => {
    const selectedFile = e.target.files[0];
    if (selectedFile) uploadAndParseResume(selectedFile);
  };

  // Phase 0: Resume Upload and Parse
  const uploadAndParseResume = async (selectedFile) => {
    const ext = selectedFile.name.split('.').pop().toLowerCase();
    if (ext !== 'pdf' && ext !== 'docx') {
      setError('Unsupported file type. Please upload a PDF or DOCX file.');
      return;
    }

    setFile(selectedFile);
    setError(null);
    setParsingLoading(true);
    setParseProgress(0);

    const progressInterval = setInterval(() => {
      setParseProgress((prev) => {
        if (prev >= 90) {
          clearInterval(progressInterval);
          return 90;
        }
        return prev + Math.floor(Math.random() * 15) + 5;
      });
    }, 150);

    const formData = new FormData();
    formData.append('file', selectedFile);

    try {
      const response = await fetch(`${API_BASE_URL}/api/v1/resume/parse`, {
        method: 'POST',
        body: formData,
      });
      clearInterval(progressInterval);

      if (!response.ok) {
        const errorJson = await response.json().catch(() => ({}));
        throw new Error(errorJson.error || 'Failed to parse resume.');
      }

      const result = await response.json();
      setParseProgress(100);
      setTimeout(() => {
        setParsedName(result.name || '');
        setParsedEmail(result.email || '');
        setRawTextLength(result.rawTextLength || 0);
        setParsingLoading(false);
      }, 300);
    } catch (err) {
      clearInterval(progressInterval);
      setParsingLoading(false);
      setError(err.message || 'An error occurred during resume parsing.');
      setFile(null);
    }
  };

  // Dynamic Weight Adjustment (auto-normalize other weights so they sum to 1.0)
  const handleWeightChange = (platform, val) => {
    const numVal = parseFloat(val);
    setWeights(prev => {
      const updated = { ...prev, [platform]: numVal };
      const sum = Object.values(updated).reduce((a, b) => a + b, 0);
      if (sum === 0) return prev;

      // Normalize so sum is exactly 1.0
      const normalized = {};
      for (const k in updated) {
        normalized[k] = parseFloat((updated[k] / sum).toFixed(2));
      }
      return normalized;
    });
  };

  // Phase 1: Real-Time SSE Streaming Profile Discovery
  const handleSearch = (emailToSearch) => {
    if (!emailToSearch || !isValidEmail(emailToSearch)) {
      setError('Please enter a valid email address.');
      return;
    }

    setError(null);
    setDiscoveryLoading(true);
    setStep(1); // Go to loader page
    setDiscoveryData({
      email: emailToSearch,
      resolvedUsernames: { attempted: [] },
      platforms: {}
    });

    // Start Server-Sent Events listener
    const eventUrl = `${API_BASE_URL}/api/v1/osint/discover/stream?email=${encodeURIComponent(emailToSearch)}&simulateFailure=${simulateFailure}`;
    const eventSource = new EventSource(eventUrl);

    const handleEvent = (platform, dataStr) => {
      const res = JSON.parse(dataStr);
      setDiscoveryData(prev => ({
        ...prev,
        platforms: {
          ...prev.platforms,
          [platform]: res
        }
      }));
    };

    eventSource.addEventListener('github', (e) => handleEvent('github', e.data));
    eventSource.addEventListener('leetcode', (e) => handleEvent('leetcode', e.data));
    eventSource.addEventListener('codeforces', (e) => handleEvent('codeforces', e.data));
    eventSource.addEventListener('hackerrank', (e) => handleEvent('hackerrank', e.data));

    // Emitter complete triggers the error block on client-side EventSource closure
    eventSource.onerror = () => {
      eventSource.close();
      setDiscoveryLoading(false);
      setStep(2); // Go directly to Dashboard step
      // Automatically run evaluation after profiles are loaded
      triggerEvaluation(emailToSearch);
    };
  };

  // Phase 1: Direct Submit
  const handleDirectSubmit = (e) => {
    e.preventDefault();
    handleSearch(directEmail);
  };

  // Phase 1: Resume Submit
  const handleResumeSubmit = () => {
    handleSearch(parsedEmail);
  };

  // Trigger POST /api/v1/osint/evaluate
  const triggerEvaluation = async (emailToEvaluate) => {
    setEvaluationLoading(true);
    try {
      const response = await fetch(`${API_BASE_URL}/api/v1/osint/evaluate`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          email: emailToEvaluate,
          jobCriteria: {
            role,
            minGithubRepos: parseInt(minGithubRepos),
            minGithubStars: parseInt(minGithubStars),
            minLeetcodeSolved: parseInt(minLeetcodeSolved),
            minCodeforcesRating: parseInt(minCodeforcesRating),
            requiredPlatforms: ['github'], // GitHub is default required
            weights
          }
        })
      });

      if (!response.ok) {
        const errorJson = await response.json().catch(() => ({}));
        throw new Error(errorJson.error || 'Failed to score candidate.');
      }

      const result = await response.json();
      setEvaluationResult(result);
    } catch (err) {
      setError('Evaluation scoring failed: ' + err.message);
    } finally {
      setEvaluationLoading(false);
    }
  };

  // Reset App
  const handleReset = () => {
    setFile(null);
    setDirectEmail('');
    setParsedName('');
    setParsedEmail('');
    setRawTextLength(0);
    setDiscoveryData(null);
    setEvaluationResult(null);
    setError(null);
    setStep(0);
    setDashboardTab('screening');
  };

  // Calculate Fairness Adjusted Score
  const calculateAdjustedScore = () => {
    if (!evaluationResult || !discoveryData) return 0;

    let activeWeightSum = 0.0;
    let activeScoreSum = 0.0;

    evaluationResult.breakdown.forEach(item => {
      let platformKey = '';
      if (item.criterion.includes('GitHub')) platformKey = 'github';
      else if (item.criterion.includes('LeetCode')) platformKey = 'leetcode';
      else if (item.criterion.includes('Codeforces')) platformKey = 'codeforces';
      else if (item.criterion.includes('HackerRank')) platformKey = 'hackerrank';

      const platformResult = discoveryData.platforms[platformKey];
      if (platformResult && platformResult.found) {
        let actualVal = parseFloat(item.actual || 0);
        let reqVal = parseFloat(item.required || 0);
        let subScore = 0.0;

        if (item.criterion.includes('HackerRank')) {
          subScore = 1.0;
        } else {
          subScore = reqVal > 0 ? Math.min(actualVal / reqVal, 1.0) : 1.0;
        }

        activeScoreSum += subScore * item.weight;
        activeWeightSum += item.weight;
      }
    });

    if (activeWeightSum === 0) return 0;
    return Math.round((activeScoreSum / activeWeightSum) * 100);
  };

  const getAdjustedBand = (score) => {
    if (score >= 80) return 'Strong Match';
    if (score >= 50) return 'Possible Match';
    return 'Below Threshold';
  };

  // Setup Radar Chart Data
  const getRadarData = () => {
    if (!discoveryData) return [];
    const gh = discoveryData.platforms.github;
    const lc = discoveryData.platforms.leetcode;
    const cf = discoveryData.platforms.codeforces;
    const hr = discoveryData.platforms.hackerrank;

    const ghRepos = gh?.found ? gh.stats.publicRepos : 0;
    const ghStars = gh?.found ? gh.stats.stars : 0;
    const lcSolved = lc?.found ? lc.stats.totalSolved : 0;
    const cfRating = cf?.found ? cf.stats.rating : 0;
    const hrBadges = hr?.found ? hr.stats.badges : 0;

    return [
      { subject: 'DSA (LeetCode)', Candidate: Math.min((lcSolved / minLeetcodeSolved) * 100, 100) || 0, Threshold: 100 },
      { subject: 'Repos (GitHub)', Candidate: Math.min((ghRepos / minGithubRepos) * 100, 100) || 0, Threshold: 100 },
      { subject: 'Stars (GitHub)', Candidate: Math.min((ghStars / minGithubStars) * 100, 100) || 0, Threshold: 100 },
      { subject: 'Competitive (CF)', Candidate: Math.min((cfRating / minCodeforcesRating) * 100, 100) || 0, Threshold: 100 },
      { subject: 'Breadth (HR Badges)', Candidate: hrBadges > 0 ? 100 : 0, Threshold: 100 },
    ];
  };

  // Copy share consent link to clipboard
  const handleCopyConsentLink = () => {
    const mockLink = `${window.location.origin}/profile/candidate-share-${Math.floor(Math.random() * 9000) + 1000}`;
    navigator.clipboard.writeText(mockLink);
    setCopiedConsentLink(true);
    setTimeout(() => setCopiedConsentLink(false), 2000);
  };

  return (
    <div className="container">
      {/* App Header */}
      <header className="app-header">
        <h1 className="app-title">Coding-Profile Aggregator</h1>
        <p className="app-subtitle">OSINT Live Discovery Dashboard + Smart Recruiter Screening</p>
      </header>

      {/* Global Error Banner */}
      {error && (
        <div className="error-alert">
          <svg width="20" height="20" viewBox="0 0 20 20" fill="currentColor" style={{ flexShrink: 0 }}>
            <path fillRule="evenodd" d="M18 10a8 8 0 11-16 0 8 8 0 0116 0zm-7 4a1 1 0 11-2 0 1 1 0 012 0zm-1-9a1 1 0 00-1 1v4a1 1 0 102 0V6a1 1 0 00-1-1z" clipRule="evenodd" />
          </svg>
          <span>{error}</span>
        </div>
      )}

      {/* STEP 0: Toggle Search Tabs Form */}
      {step === 0 && (
        <>
          <div className="tabs-navigation">
            <button 
              className={`tab-btn ${searchTab === 'email' ? 'active' : ''}`} 
              onClick={() => setSearchTab('email')}
            >
              🔍 Search by Email
            </button>
            <button 
              className={`tab-btn ${searchTab === 'resume' ? 'active' : ''}`} 
              onClick={() => setSearchTab('resume')}
            >
              📄 Upload Resume
            </button>
          </div>

          <div className="upload-card">
            {/* Search by Email Tab */}
            {searchTab === 'email' && (
              <form className="parsed-form" onSubmit={handleDirectSubmit}>
                <div className="form-group">
                  <label className="form-label">Candidate Email Address</label>
                  <input 
                    type="email" 
                    className="form-input" 
                    value={directEmail} 
                    onChange={(e) => setDirectEmail(e.target.value)} 
                    placeholder="e.g. candidate@gmail.com"
                    required
                  />
                </div>

                <div className="slider-container">
                  <div className="form-title" style={{ fontSize: '0.95rem', marginBottom: '12px' }}>
                    ⚖️ Target Role Criteria & Weights
                  </div>
                  
                  <div className="form-grid">
                    <div className="form-group">
                      <label className="form-label">Target Role Name</label>
                      <input 
                        type="text" 
                        className="form-input" 
                        value={role} 
                        onChange={(e) => setRole(e.target.value)}
                      />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Min LeetCode Solved</label>
                      <input 
                        type="number" 
                        className="form-input" 
                        value={minLeetcodeSolved} 
                        onChange={(e) => setMinLeetcodeSolved(e.target.value)}
                      />
                    </div>
                  </div>

                  <div className="form-grid">
                    <div className="form-group">
                      <label className="form-label">Min GitHub Repos</label>
                      <input 
                        type="number" 
                        className="form-input" 
                        value={minGithubRepos} 
                        onChange={(e) => setMinGithubRepos(e.target.value)}
                      />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Min GitHub Stars</label>
                      <input 
                        type="number" 
                        className="form-input" 
                        value={minGithubStars} 
                        onChange={(e) => setMinGithubStars(e.target.value)}
                      />
                    </div>
                  </div>

                  {/* Slide weights */}
                  <div className="slider-item">
                    <div className="slider-header">
                      <span>GitHub Weight</span>
                      <span>{Math.round(weights.github * 100)}%</span>
                    </div>
                    <input 
                      type="range" 
                      className="slider-input" 
                      min="0" 
                      max="1" 
                      step="0.05"
                      value={weights.github} 
                      onChange={(e) => handleWeightChange('github', e.target.value)}
                    />
                  </div>
                  <div className="slider-item">
                    <div className="slider-header">
                      <span>LeetCode Weight</span>
                      <span>{Math.round(weights.leetcode * 100)}%</span>
                    </div>
                    <input 
                      type="range" 
                      className="slider-input" 
                      min="0" 
                      max="1" 
                      step="0.05"
                      value={weights.leetcode} 
                      onChange={(e) => handleWeightChange('leetcode', e.target.value)}
                    />
                  </div>
                  <div className="slider-item">
                    <div className="slider-header">
                      <span>Codeforces Weight</span>
                      <span>{Math.round(weights.codeforces * 100)}%</span>
                    </div>
                    <input 
                      type="range" 
                      className="slider-input" 
                      min="0" 
                      max="1" 
                      step="0.05"
                      value={weights.codeforces} 
                      onChange={(e) => handleWeightChange('codeforces', e.target.value)}
                    />
                  </div>
                </div>

                <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
                  Discover & Screen Candidate
                </button>
              </form>
            )}

            {/* Upload Resume Tab */}
            {searchTab === 'resume' && (
              <>
                {!file && !parsingLoading && (
                  <div 
                    className="dropzone"
                    onDragOver={handleDragOver}
                    onDrop={handleDrop}
                    onClick={() => fileInputRef.current.click()}
                  >
                    <input 
                      type="file" 
                      ref={fileInputRef} 
                      style={{ display: 'none' }} 
                      onChange={handleFileSelect}
                      accept=".pdf,.docx"
                    />
                    <svg className="upload-icon" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={1.5} d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M15 13l-3-3m0 0l-3 3m3-3v12" />
                    </svg>
                    <p className="upload-text-main">Drag and drop resume here</p>
                    <p className="upload-text-sub">Extract contact details to begin</p>
                  </div>
                )}

                {parsingLoading && (
                  <div className="loader-container">
                    <svg height="80" width="80" className="progress-ring">
                      <circle stroke="rgba(255, 255, 255, 0.04)" fill="transparent" strokeWidth="6" r="30" cx="40" cy="40"/>
                      <circle 
                        stroke="var(--accent-primary)" 
                        fill="transparent" 
                        strokeWidth="6" 
                        strokeDasharray={`${2 * Math.PI * 30}`} 
                        strokeDashoffset={`${2 * Math.PI * 30 - (parseProgress / 100) * (2 * Math.PI * 30)}`}
                        strokeLinecap="round" 
                        r="30" 
                        cx="40" 
                        cy="40" 
                        className="progress-ring-circle"
                      />
                    </svg>
                    <p className="loader-text">Extracting fields from resume... {parseProgress}%</p>
                  </div>
                )}

                {file && !parsingLoading && (
                  <div className="parsed-form">
                    <h3 className="form-title">📄 Resume Fields Extracted</h3>
                    
                    <div className="form-grid">
                      <div className="form-group">
                        <label className="form-label">Full Name</label>
                        <input 
                          type="text" 
                          className="form-input" 
                          value={parsedName} 
                          onChange={(e) => setParsedName(e.target.value)}
                        />
                      </div>
                      <div className="form-group">
                        <label className="form-label">Email Address</label>
                        <input 
                          type="email" 
                          className="form-input" 
                          value={parsedEmail} 
                          onChange={(e) => setParsedEmail(e.target.value)}
                        />
                      </div>
                    </div>

                    <div className="button-group">
                      <button className="btn btn-secondary" onClick={handleReset}>
                        Discard
                      </button>
                      <button className="btn btn-primary" onClick={handleResumeSubmit}>
                        Discover & Screen
                      </button>
                    </div>
                  </div>
                )}
              </>
            )}
          </div>
        </>
      )}

      {/* STEP 1: Live SSE Card Loading */}
      {step === 1 && discoveryData && (
        <div style={{ width: '100%', maxWidth: '1000px', display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
          <div className="results-header">
            <div className="results-meta">
              <p className="results-email">Searching Profile: {discoveryData.email}</p>
              <p className="results-timestamp">Streaming real-time unauthenticated pings (GitHub, LeetCode)...</p>
            </div>
          </div>

          <div className="results-grid">
            <GithubCard result={discoveryData.platforms.github} />
            <LeetcodeCard result={discoveryData.platforms.leetcode} />
            <CodeforcesCard result={discoveryData.platforms.codeforces} />
            <HackerRankCard result={discoveryData.platforms.hackerrank} />
          </div>
        </div>
      )}

      {/* STEP 2: Dashboard Results */}
      {step === 2 && discoveryData && (
        <div style={{ width: '100%', maxWidth: '1000px', display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
          
          {/* Main Dashboard Navigation */}
          <div className="results-header">
            <div className="tabs-navigation" style={{ marginBottom: 0 }}>
              <button 
                className={`tab-btn ${dashboardTab === 'screening' ? 'active' : ''}`} 
                onClick={() => setDashboardTab('screening')}
              >
                🎯 Job-Fit Screening
              </button>
              <button 
                className={`tab-btn ${dashboardTab === 'profiles' ? 'active' : ''}`} 
                onClick={() => setDashboardTab('profiles')}
              >
                💻 Coding Profiles
              </button>
              <button 
                className={`tab-btn ${dashboardTab === 'share' ? 'active' : ''}`} 
                onClick={() => setDashboardTab('share')}
              >
                🔗 Share & Consent
              </button>
            </div>
            
            <button className="btn btn-secondary" onClick={handleReset}>
              Search New Candidate
            </button>
          </div>

          {/* TAB 1: Job-Fit Screening View */}
          {dashboardTab === 'screening' && (
            <div className="fit-score-dashboard">
              {evaluationLoading ? (
                <div className="loader-container">
                  <p className="loader-text">Calculating job-fit indexes...</p>
                </div>
              ) : (
                evaluationResult && (
                  <>
                    {/* Top Row: Score circle & Radar Chart */}
                    <div className="fit-top-row">
                      {/* Circle Fit Card */}
                      <div className="fit-circle-card">
                        <div className="toggle-switch-container" style={{ position: 'absolute', top: '16px', right: '16px' }}>
                          <span className="switch-label">Fairness Audit</span>
                          <label className="switch">
                            <input 
                              type="checkbox" 
                              checked={isFairnessEnabled}
                              onChange={(e) => setIsFairnessEnabled(e.target.checked)}
                            />
                            <span className="slider"></span>
                          </label>
                        </div>

                        <div className="fit-score-circle">
                          <svg height="160" width="160" className="progress-ring">
                            <circle stroke="rgba(255, 255, 255, 0.04)" fill="transparent" strokeWidth="10" r="70" cx="80" cy="80"/>
                            <circle 
                              stroke={isFairnessEnabled ? 'var(--accent-primary)' : 'var(--leetcode-accent)'} 
                              fill="transparent" 
                              strokeWidth="10" 
                              strokeDasharray={`${2 * Math.PI * 70}`} 
                              strokeDashoffset={`${2 * Math.PI * 70 - ((isFairnessEnabled ? calculateAdjustedScore() : evaluationResult.overallScore) / 100) * (2 * Math.PI * 70)}`}
                              strokeLinecap="round" 
                              r="70" 
                              cx="80" 
                              cy="80" 
                              className="progress-ring-circle"
                            />
                          </svg>
                          <div className="fit-score-number">
                            {isFairnessEnabled ? calculateAdjustedScore() : evaluationResult.overallScore}%
                          </div>
                        </div>

                        <div className={`fit-band-badge ${
                          (isFairnessEnabled ? getAdjustedBand(calculateAdjustedScore()) : evaluationResult.band).toLowerCase().split(' ')[0]
                        }`}>
                          {isFairnessEnabled ? getAdjustedBand(calculateAdjustedScore()) : evaluationResult.band}
                        </div>
                      </div>

                      {/* Recharts Radar Chart */}
                      <div className="radar-card">
                        <div style={{ width: '100%', height: '240px' }}>
                          <ResponsiveContainer width="100%" height="100%">
                            <RadarChart cx="50%" cy="50%" outerRadius="80%" data={getRadarData()}>
                              <PolarGrid stroke="rgba(255,255,255,0.08)" />
                              <PolarAngleAxis dataKey="subject" tick={{ fill: 'var(--text-secondary)', fontSize: 11 }} />
                              <PolarRadiusAxis angle={30} domain={[0, 100]} tick={{ fill: 'var(--text-muted)' }} />
                              <Radar name="Candidate" dataKey="Candidate" stroke="var(--accent-primary)" fill="var(--accent-primary)" fillOpacity={0.4} />
                              <Radar name="Threshold" dataKey="Threshold" stroke="#3B82F6" fill="none" strokeDasharray="3 3" />
                            </RadarChart>
                          </ResponsiveContainer>
                        </div>
                      </div>
                    </div>

                    {/* AI Explainability Summary */}
                    <div className="summary-card">
                      <div className="summary-title">
                        🧠 Explainability summary (Gemini/Claude generated)
                      </div>
                      <div className="summary-text">"{evaluationResult.summary}"</div>
                    </div>

                    {/* Criteria Table */}
                    <div className="breakdown-card">
                      <table className="breakdown-table">
                        <thead>
                          <tr>
                            <th>Scoring Criterion</th>
                            <th>Actual Value</th>
                            <th>Target Value</th>
                            <th>Status</th>
                            <th>Weight</th>
                          </tr>
                        </thead>
                        <tbody>
                          {evaluationResult.breakdown.map((item) => (
                            <tr key={item.criterion}>
                              <td>{item.criterion}</td>
                              <td>{item.actual !== null ? item.actual : <span style={{ color: 'var(--text-muted)' }}>Missing</span>}</td>
                              <td>{item.required}</td>
                              <td>
                                {item.note ? (
                                  <span style={{ color: 'var(--text-muted)', fontSize: '0.85rem' }}>{item.note}</span>
                                ) : item.passed ? (
                                  <span className="icon-badge passed">✓ Pass</span>
                                ) : (
                                  <span className="icon-badge failed">✗ Gaps</span>
                                )}
                              </td>
                              <td>{Math.round(item.weight * 100)}%</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>

                    {/* Bias Disclaimer */}
                    <div className="disclaimer-banner">
                      <span style={{ fontSize: '1.2rem' }}>⚠️</span>
                      <p>{evaluationResult.disclaimer}</p>
                    </div>
                  </>
                )
              )}
            </div>
          )}

          {/* TAB 2: Raw Profiles View (dashboard cards) */}
          {dashboardTab === 'profiles' && (
            <div className="results-grid">
              <GithubCard result={discoveryData.platforms.github} />
              <LeetcodeCard result={discoveryData.platforms.leetcode} />
              <CodeforcesCard result={discoveryData.platforms.codeforces} />
              <HackerRankCard result={discoveryData.platforms.hackerrank} />
            </div>
          )}

          {/* TAB 3: Consent & Share Tab */}
          {dashboardTab === 'share' && (
            <div className="upload-card" style={{ maxWidth: '1000px', textAlign: 'left' }}>
              <div className="form-title" style={{ color: 'var(--accent-primary)' }}>
                🔒 Candidate-Facing Consent & Transparency Link
              </div>
              <p style={{ color: 'var(--text-secondary)', marginBottom: '16px', lineHeight: '1.5' }}>
                Reframing candidate OSINT into a candidate-controlled public profile. Send this transparency link to the candidate so they can review their aggregated data, select what is shared, or opt-out before submission.
              </p>
              
              <div className="form-group" style={{ background: 'rgba(0,0,0,0.2)', padding: '16px', borderRadius: 'var(--radius-md)', border: '1px solid var(--border-color)', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <code style={{ fontSize: '0.9rem', color: 'var(--text-primary)' }}>
                  {window.location.origin}/profile/candidate-share-3829
                </code>
                <button className="btn btn-secondary" onClick={handleCopyConsentLink} style={{ padding: '8px 16px', fontSize: '0.85rem' }}>
                  {copiedConsentLink ? 'Copied! ✓' : 'Copy Link'}
                </button>
              </div>
            </div>
          )}

        </div>
      )}

      <footer className="footer">
        <p>Candidate Profiler Aggregator System © 2026</p>
      </footer>
    </div>
  );
}

// GitHub Card Component
function GithubCard({ result }) {
  if (!result) return <SkeletonCard platform="GitHub" />;
  if (!result.found) {
    return <NotFoundCard platform="GitHub" logo="GH" reason={result.reason || 'no matching user'} />;
  }

  const { username, profileUrl, avatarUrl, stats } = result;

  return (
    <div className="platform-card github">
      <div className="card-header">
        <div className="platform-info">
          {avatarUrl ? (
            <img className="platform-avatar" src={avatarUrl} alt={`${username} avatar`} />
          ) : (
            <div className="platform-avatar-fallback">GH</div>
          )}
          <div className="platform-details">
            <div className="platform-name">GitHub</div>
            <div className="platform-handle">@{username}</div>
          </div>
        </div>
        <span className="badge-status found">Found</span>
      </div>

      <div className="card-stats">
        <div className="stats-grid">
          <div className="stat-item">
            <div className="stat-val">{stats.publicRepos}</div>
            <div className="stat-lbl">Repos</div>
          </div>
          <div className="stat-item">
            <div className="stat-val">{stats.stars}</div>
            <div className="stat-lbl">Stars</div>
          </div>
          <div className="stat-item">
            <div className="stat-val">{stats.followers}</div>
            <div className="stat-lbl">Followers</div>
          </div>
        </div>
        {stats.topLanguages && stats.topLanguages.length > 0 && (
          <div style={{ marginTop: '12px', textAlign: 'left' }}>
            <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>Top Languages:</span>
            <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
              {stats.topLanguages.map((lang) => (
                <span key={lang} style={{ background: 'rgba(255,255,255,0.05)', padding: '2px 8px', borderRadius: '12px', fontSize: '0.75rem', color: 'var(--text-secondary)' }}>
                  {lang}
                </span>
              ))}
            </div>
          </div>
        )}
      </div>

      <div className="card-link-container">
        <a className="card-link" href={profileUrl} target="_blank" rel="noopener noreferrer">
          View Profile
          <svg width="14" height="14" fill="none" viewBox="0 0 24 24" stroke="currentColor">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" />
          </svg>
        </a>
      </div>
    </div>
  );
}

// LeetCode Card Component
function LeetcodeCard({ result }) {
  if (!result) return <SkeletonCard platform="LeetCode" />;
  if (!result.found) {
    return <NotFoundCard platform="LeetCode" logo="LC" reason={result.reason || 'no matching user'} />;
  }

  const { username, profileUrl, stats } = result;
  const total = stats.totalSolved || 0;
  const easy = stats.easySolved || 0;
  const medium = stats.mediumSolved || 0;
  const hard = stats.hardSolved || 0;

  const easyPct = total > 0 ? (easy / total) * 100 : 0;
  const mediumPct = total > 0 ? (medium / total) * 100 : 0;
  const hardPct = total > 0 ? (hard / total) * 100 : 0;

  return (
    <div className="platform-card leetcode">
      <div className="card-header">
        <div className="platform-info">
          <div className="platform-avatar-fallback" style={{ background: 'var(--leetcode-glow)', color: 'var(--leetcode-accent)' }}>LC</div>
          <div className="platform-details">
            <div className="platform-name">LeetCode</div>
            <div className="platform-handle">@{username}</div>
          </div>
        </div>
        <span className="badge-status found">Found</span>
      </div>

      <div className="card-stats">
        <div className="stats-grid">
          <div className="stat-item" style={{ borderColor: 'rgba(0, 184, 163, 0.2)' }}>
            <div className="stat-val" style={{ color: '#00B8A3' }}>{easy}</div>
            <div className="stat-lbl">Easy</div>
          </div>
          <div className="stat-item" style={{ borderColor: 'rgba(255, 192, 30, 0.2)' }}>
            <div className="stat-val" style={{ color: '#FFC01E' }}>{medium}</div>
            <div className="stat-lbl">Medium</div>
          </div>
          <div className="stat-item" style={{ borderColor: 'rgba(239, 71, 67, 0.2)' }}>
            <div className="stat-val" style={{ color: '#EF4743' }}>{hard}</div>
            <div className="stat-lbl">Hard</div>
          </div>
        </div>
        
        <div className="leetcode-progress">
          <div className="leetcode-bar easy" style={{ width: `${easyPct}%` }}></div>
          <div className="leetcode-bar medium" style={{ width: `${mediumPct}%` }}></div>
          <div className="leetcode-bar hard" style={{ width: `${hardPct}%` }}></div>
        </div>
        <p style={{ fontSize: '0.8rem', color: 'var(--text-muted)', marginTop: '8px', textAlign: 'center' }}>
          Total Solved: <strong style={{ color: 'var(--text-primary)' }}>{total}</strong>
        </p>
        {stats.topTopics && stats.topTopics.length > 0 && (
          <div style={{ marginTop: '16px', textAlign: 'left' }}>
            <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)', display: 'block', marginBottom: '6px' }}>Top Solved Topics:</span>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '6px' }}>
              {stats.topTopics.map((topic) => (
                <div key={topic.topicName} style={{ background: 'rgba(0,0,0,0.15)', padding: '4px 8px', borderRadius: '4px', display: 'flex', justifyContent: 'space-between', fontSize: '0.75rem', border: '1px solid rgba(255,255,255,0.02)' }}>
                  <span style={{ color: 'var(--text-secondary)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', maxWidth: '85px' }} title={topic.topicName}>
                    {topic.topicName}
                  </span>
                  <strong style={{ color: 'var(--leetcode-accent)' }}>{topic.solvedCount}</strong>
                </div>
              ))}
            </div>
          </div>
        )}
      </div>

      <div className="card-link-container">
        <a className="card-link" href={profileUrl} target="_blank" rel="noopener noreferrer">
          View Profile
          <svg width="14" height="14" fill="none" viewBox="0 0 24 24" stroke="currentColor">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" />
          </svg>
        </a>
      </div>
    </div>
  );
}

// Codeforces Card Component
function CodeforcesCard({ result }) {
  if (!result) return <SkeletonCard platform="Codeforces" />;
  if (!result.found) {
    return <NotFoundCard platform="Codeforces" logo="CF" reason={result.reason || 'no matching user'} />;
  }

  const { username, profileUrl, avatarUrl, stats } = result;

  const getRankColor = (rank) => {
    const r = rank.toLowerCase();
    if (r.includes('candidate') || r.includes('master')) return '#FF5555';
    if (r.includes('expert')) return '#AA00AA';
    if (r.includes('specialist')) return '#03A89E';
    if (r.includes('pupil')) return '#008000';
    if (r.includes('newbie')) return '#808080';
    return 'var(--codeforces-accent)';
  };

  return (
    <div className="platform-card codeforces">
      <div className="card-header">
        <div className="platform-info">
          {avatarUrl ? (
            <img className="platform-avatar" src={avatarUrl} alt={`${username} avatar`} />
          ) : (
            <div className="platform-avatar-fallback" style={{ background: 'var(--codeforces-glow)', color: 'var(--codeforces-accent)' }}>CF</div>
          )}
          <div className="platform-details">
            <div className="platform-name">Codeforces</div>
            <div className="platform-handle">@{username}</div>
          </div>
        </div>
        <span className="badge-status found">Found</span>
      </div>

      <div className="card-stats">
        <div className="cf-rating-section">
          <div className="stat-item" style={{ flex: 1, marginRight: '8px' }}>
            <div className="stat-val">{stats.rating}</div>
            <div className="stat-lbl">Rating</div>
          </div>
          <div className="stat-item" style={{ flex: 1 }}>
            <div className="stat-val">{stats.maxRating}</div>
            <div className="stat-lbl">Max Rating</div>
          </div>
        </div>
        <p style={{ textAlign: 'center', marginTop: '12px', fontSize: '0.9rem', color: 'var(--text-secondary)' }}>
          Rank: <strong className="cf-rank" style={{ color: getRankColor(stats.rank) }}>{stats.rank}</strong>
        </p>
      </div>

      <div className="card-link-container">
        <a className="card-link" href={profileUrl} target="_blank" rel="noopener noreferrer">
          View Profile
          <svg width="14" height="14" fill="none" viewBox="0 0 24 24" stroke="currentColor">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" />
          </svg>
        </a>
      </div>
    </div>
  );
}

// HackerRank Card Component
function HackerRankCard({ result }) {
  if (!result) return <SkeletonCard platform="HackerRank" />;
  if (!result.found) {
    return <NotFoundCard platform="HackerRank" logo="HR" reason={result.reason || 'no matching user'} />;
  }

  const { username, profileUrl, avatarUrl, stats } = result;

  return (
    <div className="platform-card hackerrank">
      <div className="card-header">
        <div className="platform-info">
          {avatarUrl ? (
            <img className="platform-avatar" src={avatarUrl} alt={`${username} avatar`} />
          ) : (
            <div className="platform-avatar-fallback" style={{ background: 'var(--hackerrank-glow)', color: 'var(--hackerrank-accent)' }}>HR</div>
          )}
          <div className="platform-details">
            <div className="platform-name">HackerRank</div>
            <div className="platform-handle">@{username}</div>
          </div>
        </div>
        <span className="badge-status found">Found</span>
      </div>

      <div className="card-stats">
        <div className="stats-grid">
          <div className="stat-item" style={{ gridColumn: 'span 2' }}>
            <div className="stat-val">{stats.school || stats.country || 'Active Hacker'}</div>
            <div className="stat-lbl">{stats.school ? 'Education' : 'Location'}</div>
          </div>
          <div className="stat-item">
            <div className="stat-val">{stats.badges}</div>
            <div className="stat-lbl">Badges</div>
          </div>
        </div>
        <p style={{ textAlign: 'center', marginTop: '12px', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
          Aggregated Badges Solved Score: <strong style={{ color: 'var(--text-primary)' }}>{stats.points}</strong>
        </p>
      </div>

      <div className="card-link-container">
        <a className="card-link" href={profileUrl} target="_blank" rel="noopener noreferrer">
          View Profile
          <svg width="14" height="14" fill="none" viewBox="0 0 24 24" stroke="currentColor">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" />
          </svg>
        </a>
      </div>
    </div>
  );
}

// NotFound Card Component
function NotFoundCard({ platform, logo, reason }) {
  return (
    <div className="platform-card not-found">
      <div className="card-header">
        <div className="platform-info">
          <div className="platform-avatar-fallback">{logo}</div>
          <div className="platform-details">
            <div className="platform-name" style={{ color: 'var(--text-muted)' }}>{platform}</div>
            <div className="platform-handle" style={{ color: 'var(--text-muted)' }}>Not Resolved</div>
          </div>
        </div>
        <span className="badge-status not-found">Not Found</span>
      </div>

      <div className="not-found-container">
        <span className="not-found-icon">🕵️‍♂️</span>
        <span className="not-found-text">Reason: {reason}</span>
      </div>
    </div>
  );
}

// Skeleton Card Component
function SkeletonCard({ platform }) {
  return (
    <div className="skeleton-card">
      <div className="skeleton-shimmer"></div>
      <div className="skeleton-header">
        <div className="skeleton-circle"></div>
        <div>
          <div className="skeleton-line skeleton-line-title" style={{ width: '100px' }}></div>
          <div className="skeleton-line skeleton-line-subtitle" style={{ width: '60px' }}></div>
        </div>
      </div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '12px' }}>
        {[1, 2, 3].map((i) => (
          <div key={i} className="stat-item" style={{ border: 'none' }}>
            <div className="skeleton-line skeleton-line-val" style={{ margin: '0 auto 6px', width: '30px' }}></div>
            <div className="skeleton-line skeleton-line-lbl" style={{ margin: '0 auto', width: '40px' }}></div>
          </div>
        ))}
      </div>
    </div>
  );
}

export default App;
